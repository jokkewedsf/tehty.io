package com.erp.backend.contracts;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.InvoiceDrafts;
import com.erp.backend.services.ProjectNumbers;
import com.erp.backend.tenancy.TenantScope;

/**
 * Kohderekisteri and huoltosopimukset (as in Finago Ecom's "toistuvat työt"). A site is a place at a
 * customer where work is done. A contract repeats a visit every N months (a new job, created
 * lead_days before the visit date) and/or a fee every N months (a draft invoice on its date). Each
 * morning the due ones are created; "Luo nyt" creates the next visit at once.
 */
@Service
public class ServiceContracts {

    public record Site(Long id, Long customerId, String customerName, String name, String address, String postalCode, String city,
                       String accessInfo, String notes) {
    }

    public record SiteInput(String name, String address, String postalCode, String city, String accessInfo, String notes) {
    }

    public record Contract(Long id, Long customerId, String customerName, Long siteId, String siteName, String name, String description,
                           Integer visitIntervalMonths, LocalDate nextVisitDate, BigDecimal visitBudget,
                           BigDecimal feeAmount, Integer feeIntervalMonths, LocalDate nextFeeDate, String feeText,
                           int leadDays, boolean active, Long lastVisitProjectId, Long lastFeeInvoiceId) {
    }

    public record ContractInput(Long customerId, Long siteId, String name, String description, Integer visitIntervalMonths, LocalDate nextVisitDate,
                                BigDecimal visitBudget, BigDecimal feeAmount, Integer feeIntervalMonths, LocalDate nextFeeDate, String feeText,
                                Integer leadDays, Boolean active) {
    }

    /** feesWaiting: fees that are due but wait until the company has its bank account and Y-tunnus in place. */
    public record RunResult(int visits, int fees, int feesWaiting) {
    }

    private static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");
    private static final DateTimeFormatter FI = DateTimeFormatter.ofPattern("d.M.yyyy");
    /** At most this many visits or fees are caught up in one go, so a long pause does not flood the lists. */
    private static final int CATCH_UP = 12;

    private final JdbcTemplate jdbc;
    private final ProjectRepository projects;
    private final CustomerRepository customers;
    private final TenantRepository tenants;
    private final InvoiceDrafts drafts;
    private final TransactionTemplate tx;

    public ServiceContracts(JdbcTemplate jdbc, ProjectRepository projects, CustomerRepository customers, TenantRepository tenants, InvoiceDrafts drafts,
                            PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.customers = customers;
        this.tenants = tenants;
        this.drafts = drafts;
        this.tx = new TransactionTemplate(transactions);
    }

    // ---- sites ----

    public List<Site> sites(Long tenantId, Long customerId) {
        String sql = "select s.*, c.name as customer_name from sites s join customers c on c.id = s.customer_id where s.tenant_id = ?"
            + (customerId == null ? "" : " and s.customer_id = ?") + " order by c.name, s.name";
        Object[] args = customerId == null ? new Object[] {tenantId} : new Object[] {tenantId, customerId};
        return jdbc.query(sql, (rs, i) -> new Site(rs.getLong("id"), rs.getLong("customer_id"), rs.getString("customer_name"), rs.getString("name"),
            rs.getString("address"), rs.getString("postal_code"), rs.getString("city"), rs.getString("access_info"), rs.getString("notes")), args);
    }

    @Transactional
    public Site addSite(Long tenantId, Long customerId, SiteInput input) {
        customer(tenantId, customerId);
        SiteInput in = clean(input);
        jdbc.update("insert into sites (tenant_id, customer_id, name, address, postal_code, city, access_info, notes, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            tenantId, customerId, in.name(), in.address(), in.postalCode(), in.city(), in.accessInfo(), in.notes(), Timestamp.from(Instant.now()));
        Long id = jdbc.queryForObject("select max(id) from sites where tenant_id = ? and customer_id = ?", Long.class, tenantId, customerId);
        return site(tenantId, id);
    }

    @Transactional
    public Site updateSite(Long tenantId, Long siteId, SiteInput input) {
        site(tenantId, siteId);
        SiteInput in = clean(input);
        jdbc.update("update sites set name = ?, address = ?, postal_code = ?, city = ?, access_info = ?, notes = ? where id = ? and tenant_id = ?",
            in.name(), in.address(), in.postalCode(), in.city(), in.accessInfo(), in.notes(), siteId, tenantId);
        return site(tenantId, siteId);
    }

    @Transactional
    public void deleteSite(Long tenantId, Long siteId) {
        site(tenantId, siteId);
        jdbc.update("update projects set site_id = null where site_id = ? and tenant_id = ?", siteId, tenantId);
        jdbc.update("update service_contracts set site_id = null where site_id = ? and tenant_id = ?", siteId, tenantId);
        jdbc.update("delete from sites where id = ? and tenant_id = ?", siteId, tenantId);
    }

    public Site site(Long tenantId, Long siteId) {
        return sites(tenantId, null).stream().filter((s) -> s.id().equals(siteId)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kohdetta ei löydy."));
    }

    // ---- contracts ----

    public List<Contract> contracts(Long tenantId) {
        return jdbc.query("""
            select k.*, c.name as customer_name, s.name as site_name from service_contracts k
            join customers c on c.id = k.customer_id left join sites s on s.id = k.site_id
            where k.tenant_id = ? order by k.active desc, c.name, k.name""", (rs, i) -> new Contract(rs.getLong("id"), rs.getLong("customer_id"),
            rs.getString("customer_name"), (Long) rs.getObject("site_id", Long.class), rs.getString("site_name"), rs.getString("name"), rs.getString("description"),
            (Integer) rs.getObject("visit_interval_months", Integer.class), date(rs.getDate("next_visit_date")), rs.getBigDecimal("visit_budget"),
            rs.getBigDecimal("fee_amount"), (Integer) rs.getObject("fee_interval_months", Integer.class), date(rs.getDate("next_fee_date")), rs.getString("fee_text"),
            rs.getInt("lead_days"), rs.getBoolean("active"), (Long) rs.getObject("last_visit_project_id", Long.class),
            (Long) rs.getObject("last_fee_invoice_id", Long.class)), tenantId);
    }

    public Contract contract(Long tenantId, Long id) {
        return contracts(tenantId).stream().filter((c) -> c.id().equals(id)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sopimusta ei löydy."));
    }

    @Transactional
    public Contract save(Long tenantId, Long id, ContractInput input) {
        if (input == null) throw bad("Sopimuksen tiedot puuttuvat.");
        customer(tenantId, input.customerId());
        if (input.siteId() != null) {
            Site site = site(tenantId, input.siteId());
            if (!site.customerId().equals(input.customerId())) throw bad("Kohde kuuluu toiselle asiakkaalle.");
        }
        String name = text(input.name(), 120);
        if (name == null) throw bad("Anna sopimukselle nimi, esim. Ilmanvaihdon kausihuolto.");
        boolean visits = input.visitIntervalMonths() != null;
        boolean fees = input.feeIntervalMonths() != null;
        if (!visits && !fees) throw bad("Valitse käyntiväli tai laskutusväli (tai molemmat).");
        if (visits && (input.visitIntervalMonths() < 1 || input.visitIntervalMonths() > 36 || input.nextVisitDate() == null)) {
            throw bad("Käyntiväli 1–36 kuukautta ja seuraavan käynnin päivä.");
        }
        if (fees) {
            if (input.feeIntervalMonths() < 1 || input.feeIntervalMonths() > 36 || input.nextFeeDate() == null) throw bad("Laskutusväli 1–36 kuukautta ja seuraavan laskun päivä.");
            if (input.feeAmount() == null || input.feeAmount().signum() <= 0) throw bad("Anna laskutettava summa (veroton).");
        }
        int lead = input.leadDays() == null ? 14 : input.leadDays();
        if (lead < 0 || lead > 90) throw bad("Työ luodaan 0–90 päivää ennen käyntiä.");
        Object[] values = {input.customerId(), input.siteId(), name, text(input.description(), 2000),
            visits ? input.visitIntervalMonths() : null, visits ? Date.valueOf(input.nextVisitDate()) : null, input.visitBudget(),
            fees ? input.feeAmount() : null, fees ? input.feeIntervalMonths() : null, fees ? Date.valueOf(input.nextFeeDate()) : null,
            text(input.feeText(), 200), lead, input.active() == null || input.active()};
        if (id == null) {
            Object[] args = new Object[values.length + 2];
            args[0] = tenantId;
            System.arraycopy(values, 0, args, 1, values.length);
            args[values.length + 1] = Timestamp.from(Instant.now());
            jdbc.update("""
                insert into service_contracts (tenant_id, customer_id, site_id, name, description, visit_interval_months, next_visit_date, visit_budget,
                  fee_amount, fee_interval_months, next_fee_date, fee_text, lead_days, active, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", args);
            id = jdbc.queryForObject("select max(id) from service_contracts where tenant_id = ?", Long.class, tenantId);
        } else {
            contract(tenantId, id);
            Object[] args = new Object[values.length + 2];
            System.arraycopy(values, 0, args, 0, values.length);
            args[values.length] = id;
            args[values.length + 1] = tenantId;
            jdbc.update("""
                update service_contracts set customer_id = ?, site_id = ?, name = ?, description = ?, visit_interval_months = ?, next_visit_date = ?,
                  visit_budget = ?, fee_amount = ?, fee_interval_months = ?, next_fee_date = ?, fee_text = ?, lead_days = ?, active = ?
                where id = ? and tenant_id = ?""", args);
        }
        return contract(tenantId, id);
    }

    @Transactional
    public void delete(Long tenantId, Long id) {
        contract(tenantId, id);
        jdbc.update("update projects set contract_id = null where contract_id = ? and tenant_id = ?", id, tenantId);
        jdbc.update("delete from service_contracts where id = ? and tenant_id = ?", id, tenantId);
    }

    /** "Luo seuraava käynti nyt": the next visit as a job at once, whatever its date. */
    @Transactional
    public Project createNextVisit(Long tenantId, Long id) {
        Contract c = contract(tenantId, id);
        if (c.visitIntervalMonths() == null) throw bad("Sopimuksessa ei ole käyntejä.");
        return visit(tenantId, c);
    }

    /** Creates every visit and fee that is due on the day; returns how many. */
    @Transactional
    public RunResult generateDue(Long tenantId, LocalDate today) {
        int visits = 0;
        int fees = 0;
        int waiting = 0;
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        boolean canInvoice = tenant.getIban() != null && !tenant.getIban().isBlank() && tenant.getBusinessId() != null && !tenant.getBusinessId().isBlank();
        for (Contract c : contracts(tenantId)) {
            if (!c.active()) continue;
            Contract current = c;
            for (int n = 0; n < CATCH_UP && current.visitIntervalMonths() != null && current.nextVisitDate() != null
                && !current.nextVisitDate().isAfter(today.plusDays(current.leadDays())); n++) {
                visit(tenantId, current);
                visits++;
                current = contract(tenantId, c.id());
            }
            boolean feeDue = current.feeIntervalMonths() != null && current.nextFeeDate() != null && !current.nextFeeDate().isAfter(today);
            if (feeDue && !canInvoice) {
                waiting++;
                continue;
            }
            for (int n = 0; n < CATCH_UP && current.feeIntervalMonths() != null && current.nextFeeDate() != null && !current.nextFeeDate().isAfter(today); n++) {
                fee(tenantId, current);
                fees++;
                current = contract(tenantId, c.id());
            }
        }
        return new RunResult(visits, fees, waiting);
    }

    @Scheduled(cron = "${app.contracts.cron:0 10 6 * * *}", zone = "Europe/Helsinki")
    public int generateAll() {
        LocalDate today = LocalDate.now(ZONE);
        int created = 0;
        for (Tenant tenant : TenantScope.asSystem(tenants::findAll)) {
            if (tenant.getStatus() != Tenant.Status.ACTIVE) continue;
            RunResult r = TenantScope.callAs(TenantScope.tenant(tenant.getId()), () -> tx.execute((status) -> generateDue(tenant.getId(), today)));
            created += r == null ? 0 : r.visits() + r.fees();
        }
        return created;
    }

    private Project visit(Long tenantId, Contract c) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        Customer customer = customer(tenantId, c.customerId());
        Site site = c.siteId() == null ? null : site(tenantId, c.siteId());
        Project p = new Project();
        p.setTenant(tenant);
        p.setName(c.name() + " " + c.nextVisitDate().format(FI));
        p.setClientName(customer.getName());
        p.setCustomer(customer);
        p.setCode(ProjectNumbers.next(projects.findByTenantId(tenantId)));
        p.setSiteAddress(site != null ? address(site.address(), site.postalCode(), site.city())
            : address(customer.getAddress(), customer.getPostalCode(), customer.getCity()));
        p.setDescription(c.description() == null ? "Sopimuksen " + c.name() + " käynti." : c.description());
        p.setStatus(ProjectStatus.PLANNING);
        p.setStartDate(c.nextVisitDate());
        p.setEndDate(c.nextVisitDate());
        p.setBudget(c.visitBudget() == null ? BigDecimal.ZERO : c.visitBudget());
        p.setRealizedCost(BigDecimal.ZERO);
        p.setProgressPercent(BigDecimal.ZERO);
        p.setSiteId(c.siteId());
        p.setContractId(c.id());
        Project saved = projects.save(p);
        jdbc.update("update service_contracts set next_visit_date = ?, last_visit_project_id = ? where id = ? and tenant_id = ?",
            Date.valueOf(c.nextVisitDate().plusMonths(c.visitIntervalMonths())), saved.getId(), c.id(), tenantId);
        return saved;
    }

    private void fee(Long tenantId, Contract c) {
        LocalDate from = c.nextFeeDate();
        LocalDate to = from.plusMonths(c.feeIntervalMonths()).minusDays(1);
        var invoice = drafts.create(tenantId, c.customerId(), null);
        String text = (c.feeText() == null ? c.name() : c.feeText()) + " " + from.format(FI) + "–" + to.format(FI);
        drafts.addLine(tenantId, invoice.getId(), new InvoiceDrafts.LineInput("LABOUR", null, text, BigDecimal.ONE, "kpl", c.feeAmount(), null));
        jdbc.update("update service_contracts set next_fee_date = ?, last_fee_invoice_id = ? where id = ? and tenant_id = ?",
            Date.valueOf(from.plusMonths(c.feeIntervalMonths())), invoice.getId(), c.id(), tenantId);
    }

    // ---- helpers ----

    private Customer customer(Long tenantId, Long customerId) {
        if (customerId == null) throw bad("Valitse asiakas.");
        return customers.findByIdAndTenantId(customerId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy."));
    }

    private static SiteInput clean(SiteInput input) {
        if (input == null) throw bad("Kohteen tiedot puuttuvat.");
        String name = text(input.name(), 120);
        if (name == null) throw bad("Anna kohteelle nimi, esim. As Oy Koivula, A-rappu.");
        String postal = text(input.postalCode(), 10);
        if (postal != null && !postal.matches("\\d{5}")) throw bad("Postinumero on viisi numeroa.");
        return new SiteInput(name, text(input.address(), 200), postal, text(input.city(), 80), text(input.accessInfo(), 500), text(input.notes(), 2000));
    }

    private static String address(String street, String postal, String city) {
        String town = String.join(" ", List.of(postal == null ? "" : postal, city == null ? "" : city)).strip();
        List<String> parts = new ArrayList<>();
        if (street != null && !street.isBlank()) parts.add(street.strip());
        if (!town.isEmpty() && (street == null || city == null || !street.contains(city))) parts.add(town);
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static LocalDate date(java.sql.Date value) {
        return value == null ? null : value.toLocalDate();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static Map<String, Object> summary(RunResult r) {
        return Map.of("visits", r.visits(), "fees", r.fees(), "feesWaiting", r.feesWaiting());
    }
}
