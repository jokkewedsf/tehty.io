package com.erp.backend.settings;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.FinnishIban;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Reads and saves a company's settings; missing parts fall back to the defaults. Only the owner changes them. */
@Service
public class CompanySettingsService {

    private static final Set<String> STATUSES = Set.of("LEAD", "PLANNING", "ACTIVE", "ON_HOLD", "COMPLETED", "CANCELLED");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AuditService audit;

    public CompanySettingsService(JdbcTemplate jdbc, ObjectMapper json, AuditService audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public CompanySettings get(Long tenantId) {
        List<String> rows = jdbc.queryForList("select settings from company_settings where tenant_id = ?", String.class, tenantId);
        if (rows.isEmpty()) return CompanySettings.defaults();
        try {
            return complete(json.readValue(rows.get(0), CompanySettings.class));
        } catch (Exception e) {
            return CompanySettings.defaults();
        }
    }

    @Transactional
    public CompanySettings update(User user, CompanySettings input) {
        if (user.getRole() != Role.OWNER || user.isViaApiKey()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Asetuksia muuttaa yrityksen omistaja.");
        CompanySettings s = validate(complete(input));
        String text;
        try {
            text = json.writeValueAsString(s);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Long tenantId = user.getTenant().getId();
        int updated = jdbc.update("update company_settings set settings = ?, updated_at = ? where tenant_id = ?", text, java.sql.Timestamp.from(Instant.now()), tenantId);
        if (updated == 0) {
            jdbc.update("insert into company_settings (tenant_id, settings, updated_at) values (?, ?, ?)", tenantId, text, java.sql.Timestamp.from(Instant.now()));
        }
        audit.record("company.settings", "Tenant", tenantId, null);
        return s;
    }

    /** Fills parts a stored or sent document leaves out with the defaults. */
    static CompanySettings complete(CompanySettings s) {
        CompanySettings d = CompanySettings.defaults();
        if (s == null) return d;
        var i = s.invoicing() == null ? d.invoicing() : s.invoicing();
        i = new CompanySettings.Invoicing(i.secondIban(), i.secondBic(), i.website(), i.lateInterest() == null ? d.invoicing().lateInterest() : i.lateInterest(),
            i.purchaseMarginPercent() == null ? BigDecimal.ZERO.setScale(2) : i.purchaseMarginPercent(), i.hideProductCodes(),
            i.reminderText() == null || i.reminderText().isBlank() ? CompanySettings.DEFAULT_REMINDER : i.reminderText(), i.tradeNames() == null ? List.of() : i.tradeNames());
        var t = s.time() == null ? d.time() : s.time();
        t = new CompanySettings.TimeRules(t.roundingMinutes(), t.defaultStart() == null ? d.time().defaultStart() : t.defaultStart(),
            t.defaultEnd() == null ? d.time().defaultEnd() : t.defaultEnd(), t.lunchMinutes(), t.autoLunch(), t.preventOverlap(), t.requireDescription(),
            t.kmExtras() == null ? List.of() : t.kmExtras());
        var c = s.calendar() == null ? d.calendar() : s.calendar();
        c = new CompanySettings.Calendar(c.dayStart() == null ? d.calendar().dayStart() : c.dayStart(), c.dayEnd() == null ? d.calendar().dayEnd() : c.dayEnd(),
            c.categories() == null ? List.of() : c.categories());
        var j = s.jobs() == null ? d.jobs() : s.jobs();
        j = new CompanySettings.Jobs(j.statusLabels() == null ? Map.of() : j.statusLabels(), j.hiddenFromTechnicians() == null ? List.of() : j.hiddenFromTechnicians(),
            j.divisions() == null ? List.of() : j.divisions());
        var sms = s.sms() == null ? d.sms() : s.sms();
        var reviews = s.reviews() == null ? d.reviews() : s.reviews();
        var permissions = s.permissions() == null ? d.permissions() : s.permissions();
        var p = s.payroll() == null ? d.payroll() : s.payroll();
        p = new CompanySettings.Payroll(p.payPeriod() == null ? "MONTH" : p.payPeriod(), blank(p.payPeriodStart()), p.flexPeriod() == null ? "MONTH" : p.flexPeriod());
        var k = s.kinds() == null ? d.kinds() : s.kinds();
        k = new CompanySettings.Kinds(withBuiltIns(k.absences(), CompanySettings.DEFAULT_ABSENCES), withBuiltIns(k.expenses(), CompanySettings.DEFAULT_EXPENSES));
        return new CompanySettings(i, t, c, j, sms, reviews, permissions, p, k);
    }

    /** A stored list keeps its order and choices; built-in kinds it lacks are added, switched on. */
    private static List<CompanySettings.Kind> withBuiltIns(List<CompanySettings.Kind> list, List<CompanySettings.Kind> builtIns) {
        List<CompanySettings.Kind> out = new ArrayList<>(list == null ? List.of() : list.stream().filter((k) -> k != null && k.code() != null).toList());
        for (var b : builtIns) if (out.stream().noneMatch((k) -> b.code().equals(k.code()))) out.add(b);
        return out;
    }

    private static CompanySettings validate(CompanySettings s) {
        var i = s.invoicing();
        String iban = blank(i.secondIban());
        if (iban != null && !FinnishIban.isValid(iban)) throw bad("Toinen tilinumero ei ole kelvollinen suomalainen IBAN.");
        String bic = blank(i.secondBic());
        if (bic != null && !bic.toUpperCase().matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?")) throw bad("Toinen BIC ei kelpaa.");
        String website = blank(i.website());
        if (website != null && (website.length() > 200 || !website.matches("(?i)(https?://)?[^\\s/]+\\.[^\\s]+"))) throw bad("Kotisivun osoite ei kelpaa.");
        if (i.lateInterest().signum() < 0 || i.lateInterest().compareTo(BigDecimal.valueOf(50)) > 0) throw bad("Viivästyskorko 0–50 %.");
        if (i.purchaseMarginPercent().signum() < 0 || i.purchaseMarginPercent().compareTo(BigDecimal.valueOf(500)) > 0) throw bad("Ostolaskujen kate 0–500 %.");
        if (i.reminderText().length() > 2000) throw bad("Muistutusteksti on liian pitkä.");
        List<String> names = clean(i.tradeNames(), 20, 120, "Aputoiminimiä voi olla enintään 20.");
        var invoicing = new CompanySettings.Invoicing(iban == null ? null : FinnishIban.compact(iban), bic == null ? null : bic.toUpperCase(), website,
            i.lateInterest(), i.purchaseMarginPercent(), i.hideProductCodes(), i.reminderText().strip(), names);

        var t = s.time();
        if (!Set.of(0, 5, 15, 30, 60).contains(t.roundingMinutes())) throw bad("Työajan pyöristys on 0, 5, 15, 30 tai 60 minuuttia.");
        if (!time(t.defaultStart()) || !time(t.defaultEnd())) throw bad("Anna oletusajat muodossa HH:MM.");
        if (t.lunchMinutes() < 0 || t.lunchMinutes() > 120) throw bad("Ruokatauko 0–120 minuuttia.");
        var timeRules = new CompanySettings.TimeRules(t.roundingMinutes(), t.defaultStart(), t.defaultEnd(), t.lunchMinutes(), t.autoLunch(),
            t.preventOverlap(), t.requireDescription(), clean(t.kmExtras(), 20, 60, "Kilometrikorvauksen lisätietoja voi olla enintään 20."));

        var c = s.calendar();
        if (!time(c.dayStart()) || !time(c.dayEnd()) || c.dayEnd().compareTo(c.dayStart()) <= 0) throw bad("Tarkista työpäivän alku ja loppu.");
        if (c.categories().size() > 20) throw bad("Luokkia voi olla enintään 20.");
        List<CompanySettings.Category> categories = new ArrayList<>();
        for (var cat : c.categories()) {
            String name = blank(cat.name());
            if (name == null) continue;
            if (cat.color() == null || !cat.color().matches("#[0-9a-fA-F]{6}")) throw bad("Luokan väri annetaan muodossa #RRGGBB.");
            categories.add(new CompanySettings.Category(name.length() > 40 ? name.substring(0, 40) : name, cat.color().toLowerCase()));
        }
        var calendar = new CompanySettings.Calendar(c.dayStart(), c.dayEnd(), categories);

        var j = s.jobs();
        Map<String, String> labels = new LinkedHashMap<>();
        j.statusLabels().forEach((k, v) -> {
            if (!STATUSES.contains(k)) throw bad("Tuntematon työn tila: " + k);
            String label = blank(v);
            if (label != null) labels.put(k, label.length() > 30 ? label.substring(0, 30) : label);
        });
        for (String hidden : j.hiddenFromTechnicians()) if (!STATUSES.contains(hidden)) throw bad("Tuntematon työn tila: " + hidden);
        var jobs = new CompanySettings.Jobs(labels, List.copyOf(j.hiddenFromTechnicians()), clean(j.divisions(), 30, 60, "Toimialoja voi olla enintään 30."));
        String sender = blank(s.sms().sender());
        // Operators show at most 11 letters or digits as the sender of a text message.
        if (sender != null && !sender.matches("[A-Za-z0-9 ]{1,11}")) throw bad("Tekstiviestin lähettäjä: enintään 11 kirjainta tai numeroa (ei ääkkösiä).");
        var sms = new CompanySettings.Sms(s.sms().dayBeforeReminder(), sender);
        String reviewUrl = blank(s.reviews().reviewUrl());
        if (reviewUrl != null && (reviewUrl.length() > 300 || !reviewUrl.matches("https://[^\\s]+"))) throw bad("Arvostelulinkin pitää alkaa https://.");
        var payroll = s.payroll();
        if (!Set.of("MONTH", "TWO_WEEKS", "WEEK").contains(payroll.payPeriod())) throw bad("Palkanmaksukausi on kuukausi, kaksi viikkoa tai viikko.");
        if (!Set.of("WEEK", "MONTH", "QUARTER", "YEAR").contains(payroll.flexPeriod())) throw bad("Liukuman seurantajakso on viikko, kuukausi, neljännes tai vuosi.");
        String anchor = payroll.payPeriodStart();
        if (!"MONTH".equals(payroll.payPeriod())) {
            if (anchor == null) throw bad("Anna päivä, josta palkanmaksukaudet lasketaan.");
            try {
                java.time.LocalDate.parse(anchor);
            } catch (java.time.format.DateTimeParseException e) {
                throw bad("Palkanmaksukauden alkupäivä on muotoa VVVV-KK-PP.");
            }
        } else {
            anchor = null;
        }
        var kinds = new CompanySettings.Kinds(kinds(s.kinds().absences(), CompanySettings.DEFAULT_ABSENCES, "poissaolo"),
            kinds(s.kinds().expenses(), CompanySettings.DEFAULT_EXPENSES, "kulukorvaus"));
        return new CompanySettings(invoicing, timeRules, calendar, jobs, sms, new CompanySettings.Reviews(reviewUrl), s.permissions(),
            new CompanySettings.Payroll(payroll.payPeriod(), anchor, payroll.flexPeriod()), kinds);
    }

    private static List<CompanySettings.Kind> kinds(List<CompanySettings.Kind> list, List<CompanySettings.Kind> builtIns, String what) {
        if (list.size() > 30) throw bad("Lajeja voi olla enintään 30.");
        List<CompanySettings.Kind> out = new ArrayList<>();
        for (var k : list) {
            boolean builtIn = builtIns.stream().anyMatch((b) -> b.code().equals(k.code()));
            if (!builtIn && !k.code().matches("C\\d{1,2}")) throw bad("Tuntematon laji: " + k.code());
            if (out.stream().anyMatch((o) -> o.code().equals(k.code()))) throw bad("Laji " + k.code() + " on kahdesti.");
            String label = blank(k.label());
            if (label == null) throw bad("Anna jokaiselle lajille nimi.");
            String payrollCode = blank(k.payrollCode());
            if (payrollCode != null && !payrollCode.matches("[A-Za-z0-9_.-]{1,20}")) throw bad("Palkkalajin koodi: enintään 20 kirjainta tai numeroa.");
            out.add(new CompanySettings.Kind(k.code(), label.length() > 40 ? label.substring(0, 40) : label, payrollCode, k.enabled()));
        }
        if (out.stream().noneMatch(CompanySettings.Kind::enabled)) throw bad("Ota käyttöön ainakin yksi " + what + "laji.");
        return out;
    }

    private static List<String> clean(List<String> values, int max, int length, String tooMany) {
        List<String> out = new ArrayList<>();
        for (String v : values) {
            String b = blank(v);
            if (b != null && !out.contains(b)) out.add(b.length() > length ? b.substring(0, length) : b);
        }
        if (out.size() > max) throw bad(tooMany);
        return out;
    }

    private static boolean time(String value) {
        return value != null && value.matches("([01]\\d|2[0-3]):[0-5]\\d");
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
