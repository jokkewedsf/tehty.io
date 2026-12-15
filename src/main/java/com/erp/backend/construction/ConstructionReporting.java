package com.erp.backend.construction;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.FinnishBusinessId;
import com.erp.backend.workforce.PayRepository;
import com.erp.backend.workforce.WorkforceRows;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Construction site reporting (rakentamisen tiedonantovelvollisuus): on a shared construction site the
 * main contractor reports every month the subcontracts and the people who worked there. This keeps the
 * site's details, builds the month's report from the hours logged on the job plus workers and
 * subcontracts added by hand, and lists what is missing. It does not file anything: the report goes
 * to the Tax Administration through its own channel.
 */
@Service
public class ConstructionReporting {

    /** Reporting applies when the whole construction project is worth more than this (VAT 0). */
    public static final BigDecimal THRESHOLD = new BigDecimal("15000");

    public record Contract(String name, String businessId, BigDecimal contractValue, LocalDate start, LocalDate end, Map<String, BigDecimal> invoicedByMonth) {
    }

    public record Worker(String name, String taxNumber, String employerName, String employerBusinessId, LocalDate start, LocalDate end) {
    }

    public record Site(String siteKey, String address, String builderName, String builderBusinessId, boolean mainContractor,
                       String mainContractorName, String mainContractorBusinessId, BigDecimal totalValue, LocalDate start, LocalDate end,
                       List<Contract> contracts, List<Worker> workers) {
    }

    public record ReportWorker(String name, String taxNumber, String employerName, String employerBusinessId, LocalDate start, LocalDate end,
                               BigDecimal hoursThisMonth, boolean ownStaff) {
    }

    public record ReportContract(String name, String businessId, BigDecimal contractValue, LocalDate start, LocalDate end, BigDecimal invoicedThisMonth) {
    }

    public record Report(String month, LocalDate dueDate, boolean required, Site site, List<ReportWorker> workers, List<ReportContract> contracts,
                         List<String> problems) {
    }

    private final JdbcTemplate jdbc;
    private final ProjectRepository projects;
    private final TimesheetEntryRepository timesheets;
    private final PayRepository pay;
    private final AuditService audit;
    private final ObjectMapper json;

    public ConstructionReporting(JdbcTemplate jdbc, ProjectRepository projects, TimesheetEntryRepository timesheets, PayRepository pay,
                                 AuditService audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.timesheets = timesheets;
        this.pay = pay;
        this.audit = audit;
        this.json = json.copy().findAndRegisterModules();
    }

    @Transactional(readOnly = true)
    public Site site(User user, long projectId) {
        Project project = project(user, projectId);
        List<String> rows = jdbc.queryForList("select data from construction_sites where project_id = ? and tenant_id = ?", String.class, projectId, user.getTenant().getId());
        if (rows.isEmpty()) {
            return new Site(null, project.getSiteAddress(), project.getClientName(), null, true, user.getTenant().getName(), user.getTenant().getBusinessId(),
                project.getBudget(), project.getStartDate(), project.getEndDate(), List.of(), List.of());
        }
        try {
            return json.readValue(rows.get(0), Site.class);
        } catch (Exception e) {
            throw new IllegalStateException("Työmaan tietoja ei voitu lukea", e);
        }
    }

    @Transactional
    public Site save(User user, long projectId, Site input) {
        project(user, projectId);
        Site site = clean(input);
        String text;
        try {
            text = json.writeValueAsString(site);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Long tenantId = user.getTenant().getId();
        Timestamp now = Timestamp.from(Instant.now());
        int updated = jdbc.update("update construction_sites set data = ?, updated_at = ? where project_id = ? and tenant_id = ?", text, now, projectId, tenantId);
        if (updated == 0) jdbc.update("insert into construction_sites (tenant_id, project_id, data, updated_at) values (?, ?, ?, ?)", tenantId, projectId, text, now);
        audit.record("construction.site_saved", "Project", projectId, null);
        return site;
    }

    @Transactional(readOnly = true)
    public Report report(User user, long projectId, YearMonth month) {
        Site site = site(user, projectId);
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        List<String> problems = new ArrayList<>();
        boolean required = site.totalValue() == null || site.totalValue().compareTo(THRESHOLD) > 0;
        if (!required) problems.add("Rakennushankkeen arvo on enintään 15 000 € (alv 0): ilmoitusvelvollisuutta ei yleensä ole.");
        if (blank(site.siteKey())) problems.add("Työmaan tunniste puuttuu (rakennuttajalta tai pääurakoitsijalta saatu työmaan yksilöivä tunniste).");
        if (blank(site.address())) problems.add("Työmaan osoite puuttuu.");
        if (blank(site.builderName()) || !validId(site.builderBusinessId())) problems.add("Rakennuttajan nimi tai Y-tunnus puuttuu tai on virheellinen.");
        if (!site.mainContractor() && !validId(site.mainContractorBusinessId())) problems.add("Pääurakoitsijan Y-tunnus puuttuu tai on virheellinen.");

        // Own staff: everyone who logged hours on the job this month; first and last day on the site overall.
        Map<Long, List<TimesheetEntry>> byUser = new LinkedHashMap<>();
        for (TimesheetEntry e : timesheets.findByProjectAndTenant(projectId, user.getTenant().getId())) {
            if (e.getUser() == null) continue;
            byUser.computeIfAbsent(e.getUser().getId(), (k) -> new ArrayList<>()).add(e);
        }
        List<ReportWorker> workers = new ArrayList<>();
        Long tenantId = user.getTenant().getId();
        for (List<TimesheetEntry> entries : byUser.values()) {
            BigDecimal hours = entries.stream().filter((e) -> !e.getWorkDate().isBefore(first) && !e.getWorkDate().isAfter(last))
                .map((e) -> e.getTotalHours() == null ? BigDecimal.ZERO : e.getTotalHours()).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (hours.signum() == 0) continue;
            User person = entries.get(0).getUser();
            LocalDate start = entries.stream().map(TimesheetEntry::getWorkDate).min(Comparator.naturalOrder()).orElse(first);
            LocalDate end = entries.stream().map(TimesheetEntry::getWorkDate).max(Comparator.naturalOrder()).orElse(last);
            String tax = pay.findByUserIdAndTenantId(person.getId(), tenantId).map(WorkforceRows.Pay::getTaxNumber).orElse(null);
            String name = (person.getFirstName() + " " + person.getLastName()).strip();
            if (!validTaxNumber(tax)) problems.add(name + ": veronumero puuttuu (Asetukset > Palkat).");
            workers.add(new ReportWorker(name, tax, user.getTenant().getName(), user.getTenant().getBusinessId(), start, end, hours, true));
        }
        for (Worker w : site.workers()) {
            if (w.start() != null && w.start().isAfter(last)) continue;
            if (w.end() != null && w.end().isBefore(first)) continue;
            if (!validTaxNumber(w.taxNumber())) problems.add(w.name() + ": veronumero puuttuu tai on virheellinen.");
            if (!validId(w.employerBusinessId())) problems.add(w.name() + ": työnantajan Y-tunnus puuttuu tai on virheellinen.");
            workers.add(new ReportWorker(w.name(), w.taxNumber(), w.employerName(), w.employerBusinessId(), w.start(), w.end(), null, false));
        }

        List<ReportContract> contracts = new ArrayList<>();
        for (Contract c : site.contracts()) {
            BigDecimal invoiced = c.invoicedByMonth() == null ? null : c.invoicedByMonth().get(month.toString());
            boolean active = (c.start() == null || !c.start().isAfter(last)) && (c.end() == null || !c.end().isBefore(first));
            if (!active && invoiced == null) continue;
            if (!validId(c.businessId())) problems.add(c.name() + ": aliurakoitsijan Y-tunnus puuttuu tai on virheellinen.");
            if (c.contractValue() == null) problems.add(c.name() + ": urakan arvo puuttuu.");
            contracts.add(new ReportContract(c.name(), c.businessId(), c.contractValue(), c.start(), c.end(), invoiced));
        }
        if (workers.isEmpty()) problems.add("Kuukaudelta ei ole työntekijöitä: ei kirjattuja tunteja eikä käsin lisättyjä työntekijöitä.");
        // Due on the 5th of the second month after the reporting month.
        LocalDate due = month.plusMonths(2).atDay(5);
        return new Report(month.toString(), due, required, site, workers, contracts, problems);
    }

    /** The month's report as CSV (semicolon, decimal comma), for checking or filing by hand. */
    public String csv(Report r) {
        StringBuilder out = new StringBuilder("﻿");
        out.append("Ilmoituskuukausi;").append(r.month()).append("\n");
        out.append("Työmaan tunniste;").append(cell(r.site().siteKey())).append("\n");
        out.append("Työmaan osoite;").append(cell(r.site().address())).append("\n");
        out.append("Rakennuttaja;").append(cell(r.site().builderName())).append(";").append(cell(r.site().builderBusinessId())).append("\n");
        out.append("Pääurakoitsija;").append(cell(r.site().mainContractorName())).append(";").append(cell(r.site().mainContractorBusinessId())).append("\n\n");
        out.append("TYÖNTEKIJÄT\nNimi;Veronumero;Työnantaja;Työnantajan Y-tunnus;Työskentely alkoi;Työskentely päättyi;Tunnit kuukaudessa\n");
        for (ReportWorker w : r.workers()) {
            out.append(cell(w.name())).append(';').append(cell(w.taxNumber())).append(';').append(cell(w.employerName())).append(';')
                .append(cell(w.employerBusinessId())).append(';').append(date(w.start())).append(';').append(date(w.end())).append(';')
                .append(w.hoursThisMonth() == null ? "" : w.hoursThisMonth().toPlainString().replace('.', ',')).append('\n');
        }
        out.append("\nALIURAKAT\nAliurakoitsija;Y-tunnus;Urakan arvo (alv 0);Alkoi;Päättyi;Laskutettu kuukaudessa\n");
        for (ReportContract c : r.contracts()) {
            out.append(cell(c.name())).append(';').append(cell(c.businessId())).append(';').append(amount(c.contractValue())).append(';')
                .append(date(c.start())).append(';').append(date(c.end())).append(';').append(amount(c.invoicedThisMonth())).append('\n');
        }
        return out.toString();
    }

    private static Site clean(Site s) {
        if (s == null) throw new IllegalArgumentException("Tiedot puuttuvat");
        if (s.siteKey() != null && s.siteKey().length() > 60) throw new IllegalArgumentException("Työmaan tunniste on liian pitkä.");
        if (!blank(s.builderBusinessId()) && !validId(s.builderBusinessId())) throw new IllegalArgumentException("Rakennuttajan Y-tunnus ei kelpaa.");
        if (!blank(s.mainContractorBusinessId()) && !validId(s.mainContractorBusinessId())) throw new IllegalArgumentException("Pääurakoitsijan Y-tunnus ei kelpaa.");
        List<Contract> contracts = s.contracts() == null ? List.of() : s.contracts().stream().filter((c) -> c != null && !blank(c.name())).toList();
        List<Worker> workers = s.workers() == null ? List.of() : s.workers().stream().filter((w) -> w != null && !blank(w.name())).toList();
        if (contracts.size() > 200 || workers.size() > 500) throw new IllegalArgumentException("Liikaa rivejä.");
        for (Contract c : contracts) {
            if (!blank(c.businessId()) && !validId(c.businessId())) throw new IllegalArgumentException(c.name() + ": Y-tunnus ei kelpaa.");
            if (c.invoicedByMonth() != null) c.invoicedByMonth().keySet().forEach((k) -> {
                if (!k.matches("\\d{4}-\\d{2}")) throw new IllegalArgumentException("Laskutuskuukausi muodossa VVVV-KK.");
            });
        }
        for (Worker w : workers) {
            if (!blank(w.taxNumber()) && !validTaxNumber(w.taxNumber())) throw new IllegalArgumentException(w.name() + ": veronumerossa on 12 numeroa.");
            if (!blank(w.employerBusinessId()) && !validId(w.employerBusinessId())) throw new IllegalArgumentException(w.name() + ": työnantajan Y-tunnus ei kelpaa.");
        }
        return new Site(trim(s.siteKey()), trim(s.address()), trim(s.builderName()), trim(s.builderBusinessId()), s.mainContractor(),
            trim(s.mainContractorName()), trim(s.mainContractorBusinessId()), s.totalValue(), s.start(), s.end(), contracts, workers);
    }

    private Project project(User user, long projectId) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Rakentamisilmoituksen tekee toimisto.");
        return projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
    }

    static boolean validTaxNumber(String s) {
        return s != null && s.replaceAll("\\s", "").matches("\\d{12}");
    }

    private static boolean validId(String s) {
        return s != null && FinnishBusinessId.isValid(s.trim());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return blank(s) ? null : s.strip();
    }

    private static String cell(String s) {
        if (s == null) return "";
        String v = s.replace("\"", "\"\"");
        return v.contains(";") || v.contains("\n") ? "\"" + v + "\"" : v;
    }

    private static String date(LocalDate d) {
        return d == null ? "" : d.getDayOfMonth() + "." + d.getMonthValue() + "." + d.getYear();
    }

    private static String amount(BigDecimal b) {
        return b == null ? "" : b.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }
}
