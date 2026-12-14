package com.erp.backend.jobs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.User;
import com.erp.backend.enums.TimesheetStatus;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseAllocationRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.workforce.ExpenseRepository;
import com.erp.backend.workforce.Workforce;

/**
 * Job report (Projektiraportti, as in Jobi): a job's hours, materials, expense claims and supplier costs
 * for a period, filtered by person and work type, with time rounding and the sign-offs. The app turns it
 * into a PDF; prices are included only when asked, so a report can go to the customer without costs.
 */
@Service
public class JobReports {

    public record Options(LocalDate from, LocalDate to, Long userId, List<Long> workTypeIds, int roundingMinutes, boolean includeSubJobs,
                          boolean hours, boolean materials, boolean expenses, boolean purchases, boolean costPrices, boolean salePrices) {
    }

    public record HourRow(LocalDate date, String weekday, String jobCode, String person, String workType, String start, String end,
                          BigDecimal hours, String description, BigDecimal salePrice, BigDecimal saleAmount, BigDecimal costAmount) {
    }

    public record MaterialRow(LocalDate date, String jobCode, String name, String sku, BigDecimal quantity, BigDecimal unitCost,
                              BigDecimal unitPrice, BigDecimal saleAmount, BigDecimal costAmount) {
    }

    public record ExpenseRow(LocalDate date, String person, String kind, BigDecimal quantity, String detail, BigDecimal amount) {
    }

    public record PurchaseRow(LocalDate date, String jobCode, String supplier, String invoiceNumber, String description, BigDecimal amount) {
    }

    public record SignoffRow(String kind, String description, String signerName, LocalDate date) {
    }

    public record Totals(BigDecimal hours, BigDecimal hoursSale, BigDecimal hoursCost, BigDecimal materialsSale, BigDecimal materialsCost,
                         BigDecimal expenses, BigDecimal purchases) {
    }

    public record Report(String jobCode, String jobName, String clientName, String siteAddress, LocalDate from, LocalDate to, int roundingMinutes,
                         List<HourRow> hours, List<MaterialRow> materials, List<ExpenseRow> expenses, List<PurchaseRow> purchases,
                         List<SignoffRow> signoffs, Totals totals) {
    }

    private static final Set<Integer> ROUNDINGS = Set.of(0, 15, 30, 60);
    private static final Locale FI = Locale.forLanguageTag("fi");

    private final ProjectRepository projects;
    private final TimesheetEntryRepository timesheets;
    private final JobMaterialRepository materials;
    private final PurchaseAllocationRepository purchases;
    private final ExpenseRepository expenses;
    private final JobSignoffRepository signoffs;
    private final Workforce workforce;

    public JobReports(ProjectRepository projects, TimesheetEntryRepository timesheets, JobMaterialRepository materials,
                      PurchaseAllocationRepository purchases, ExpenseRepository expenses, JobSignoffRepository signoffs, Workforce workforce) {
        this.projects = projects;
        this.timesheets = timesheets;
        this.materials = materials;
        this.purchases = purchases;
        this.expenses = expenses;
        this.signoffs = signoffs;
        this.workforce = workforce;
    }

    @Transactional(readOnly = true)
    public Report report(User user, long projectId, Options o) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Raportit tekee toimisto.");
        Long tenantId = user.getTenant().getId();
        Project job = projects.findByIdAndTenantId(projectId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
        if (!ROUNDINGS.contains(o.roundingMinutes())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pyöristys on 0, 15, 30 tai 60 minuuttia.");
        if (o.from() != null && o.to() != null && o.to().isBefore(o.from())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lopetus on ennen aloitusta.");
        List<Project> scope = new ArrayList<>(List.of(job));
        if (o.includeSubJobs()) {
            for (Project p : projects.findByTenantId(tenantId)) {
                if (p.getParent() != null && p.getParent().getId().equals(job.getId())) scope.add(p);
            }
        }
        var personCosts = workforce.hourlyCosts(tenantId);
        List<HourRow> hourRows = new ArrayList<>();
        List<MaterialRow> materialRows = new ArrayList<>();
        List<PurchaseRow> purchaseRows = new ArrayList<>();
        for (Project p : scope) {
            if (o.hours()) {
                for (TimesheetEntry e : timesheets.findByProjectAndTenant(p.getId(), tenantId)) {
                    if (e.getStatus() == TimesheetStatus.REJECTED || !inPeriod(e.getWorkDate(), o)) continue;
                    if (o.userId() != null && (e.getUser() == null || !e.getUser().getId().equals(o.userId()))) continue;
                    if (o.workTypeIds() != null && !o.workTypeIds().isEmpty() && (e.getWorkType() == null || !o.workTypeIds().contains(e.getWorkType().getId()))) continue;
                    BigDecimal h = round(e.getTotalHours() == null ? BigDecimal.ZERO : e.getTotalHours(), o.roundingMinutes());
                    BigDecimal rate = e.getWorkType() == null || e.getWorkType().getHourlyRate() == null ? BigDecimal.ZERO : e.getWorkType().getHourlyRate();
                    BigDecimal cost = h.multiply(JobHub.costRate(e, personCosts)).setScale(2, RoundingMode.HALF_UP);
                    hourRows.add(new HourRow(e.getWorkDate(), e.getWorkDate().getDayOfWeek().getDisplayName(TextStyle.SHORT, FI), p.getCode(),
                        e.getUser() == null ? null : (e.getUser().getFirstName() + " " + e.getUser().getLastName()).strip(),
                        e.getWorkType() == null ? null : e.getWorkType().getName(),
                        e.getStartTime() == null ? null : e.getStartTime().toString().substring(0, 5), e.getEndTime() == null ? null : e.getEndTime().toString().substring(0, 5),
                        h, e.getDescription(), o.salePrices() ? rate : null, o.salePrices() ? h.multiply(rate).setScale(2, RoundingMode.HALF_UP) : null,
                        o.costPrices() ? cost : null));
                }
            }
            if (o.materials()) {
                for (JobMaterial m : materials.findByProjectAndTenant(p.getId(), tenantId)) {
                    LocalDate date = m.getCreatedAt() == null ? null : m.getCreatedAt().toLocalDate();
                    if (date != null && !inPeriod(date, o)) continue;
                    BigDecimal qty = m.getQuantity() == null ? BigDecimal.ZERO : m.getQuantity();
                    BigDecimal unitCost = m.getUnitCost() != null ? m.getUnitCost() : m.getMaterial() == null ? null : m.getMaterial().getPurchasePrice();
                    BigDecimal unitPrice = m.getUnitPrice();
                    materialRows.add(new MaterialRow(date, p.getCode(), m.getMaterial() == null ? "Materiaali" : m.getMaterial().getName(),
                        m.getMaterial() == null ? null : m.getMaterial().getSku(), qty,
                        o.costPrices() ? unitCost : null, o.salePrices() ? unitPrice : null,
                        o.salePrices() && unitPrice != null ? qty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP) : null,
                        o.costPrices() && unitCost != null ? qty.multiply(unitCost).setScale(2, RoundingMode.HALF_UP) : null));
                }
            }
            if (o.purchases()) {
                for (PurchaseAllocation a : purchases.findByProject(p.getId(), tenantId)) {
                    var inv = a.getPurchaseInvoice();
                    if (inv == null || !inPeriod(inv.getInvoiceDate(), o)) continue;
                    purchaseRows.add(new PurchaseRow(inv.getInvoiceDate(), p.getCode(), inv.getSupplierName(), inv.getInvoiceNumber(),
                        a.getDescription() != null ? a.getDescription() : inv.getDescription(), o.costPrices() ? a.getAmount() : null));
                }
            }
        }
        List<ExpenseRow> expenseRows = new ArrayList<>();
        if (o.expenses()) {
            var ids = scope.stream().map(Project::getId).toList();
            var names = new java.util.HashMap<Long, String>();
            workforce.pay(user).forEach((p) -> names.put(p.userId(), p.name()));
            for (var x : expenses.findByTenantId(tenantId)) {
                if (x.getProjectId() == null || !ids.contains(x.getProjectId()) || "REJECTED".equals(x.getStatus()) || !inPeriod(x.getClaimDate(), o)) continue;
                if (o.userId() != null && !x.getUserId().equals(o.userId())) continue;
                expenseRows.add(new ExpenseRow(x.getClaimDate(), names.get(x.getUserId()), Workforce.EXPENSE_KINDS.get(x.getKind()), x.getQuantity(),
                    x.getRoute() != null ? x.getRoute() : x.getDescription(), x.getAmount()));
            }
        }
        List<SignoffRow> signoffRows = signoffs.findByProjectIdIn(scope.stream().map(Project::getId).toList()).stream()
            .filter((s) -> inPeriod(s.getSignedAt().atZone(ZoneId.of("Europe/Helsinki")).toLocalDate(), o))
            .sorted(Comparator.comparing(JobRows.Signoff::getSignedAt))
            .map((s) -> new SignoffRow(s.getKind(), s.getDescription(), s.getSignerName(), s.getSignedAt().atZone(ZoneId.of("Europe/Helsinki")).toLocalDate()))
            .toList();
        hourRows.sort(Comparator.comparing(HourRow::date).thenComparing((r) -> r.start() == null ? "" : r.start()));
        materialRows.sort(Comparator.comparing((MaterialRow r) -> r.date() == null ? LocalDate.MIN : r.date()));
        purchaseRows.sort(Comparator.comparing(PurchaseRow::date));
        expenseRows.sort(Comparator.comparing(ExpenseRow::date));
        Totals totals = new Totals(sum(hourRows.stream().map(HourRow::hours).toList()), o.salePrices() ? sum(hourRows.stream().map(HourRow::saleAmount).toList()) : null,
            o.costPrices() ? sum(hourRows.stream().map(HourRow::costAmount).toList()) : null,
            o.salePrices() ? sum(materialRows.stream().map(MaterialRow::saleAmount).toList()) : null,
            o.costPrices() ? sum(materialRows.stream().map(MaterialRow::costAmount).toList()) : null,
            sum(expenseRows.stream().map(ExpenseRow::amount).toList()), o.costPrices() ? sum(purchaseRows.stream().map(PurchaseRow::amount).toList()) : null);
        return new Report(job.getCode(), job.getName(), job.getClientName(), job.getSiteAddress(), o.from(), o.to(), o.roundingMinutes(),
            hourRows, materialRows, expenseRows, purchaseRows, signoffRows, totals);
    }

    /** Rounds hours to the nearest step (15 min → 0.25 h); 0 leaves them as they are. */
    static BigDecimal round(BigDecimal hours, int minutes) {
        if (minutes == 0) return hours.setScale(2, RoundingMode.HALF_UP);
        BigDecimal step = BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP);
        return hours.divide(step, 0, RoundingMode.HALF_UP).multiply(step).setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean inPeriod(LocalDate date, Options o) {
        if (date == null) return true;
        return (o.from() == null || !date.isBefore(o.from())) && (o.to() == null || !date.isAfter(o.to()));
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().filter((v) -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
