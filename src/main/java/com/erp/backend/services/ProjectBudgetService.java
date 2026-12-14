package com.erp.backend.services;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectBudgetLine;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.enums.CostType;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectBudgetLineRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseAllocationRepository;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.repositories.TimesheetEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A project's cost budget by Talo80 code, and the actual costs booked against it.
 * Labour costs hours × the work type's cost rate; materials cost quantity × purchase price
 * at the time of use. Nothing here includes VAT.
 */
@Service
public class ProjectBudgetService {

    /** Field-injected so the constructor stays as it was. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.workforce.Workforce workforce;


    private final ProjectBudgetLineRepository lineRepository;
    private final ProjectRepository projectRepository;
    private final TimesheetEntryRepository timesheetRepository;
    private final JobMaterialRepository jobMaterialRepository;
    private final InvoiceRepository invoiceRepository;
    private final PurchaseAllocationRepository purchaseRepository;

    private final com.erp.backend.jobs.JobCostRepository jobCosts;

    public ProjectBudgetService(ProjectBudgetLineRepository lineRepository,
                                ProjectRepository projectRepository,
                                TimesheetEntryRepository timesheetRepository,
                                JobMaterialRepository jobMaterialRepository,
                                InvoiceRepository invoiceRepository,
                                PurchaseAllocationRepository purchaseRepository,
                                com.erp.backend.jobs.JobCostRepository jobCosts) {
        this.jobCosts = jobCosts;
        this.lineRepository = lineRepository;
        this.projectRepository = projectRepository;
        this.timesheetRepository = timesheetRepository;
        this.jobMaterialRepository = jobMaterialRepository;
        this.invoiceRepository = invoiceRepository;
        this.purchaseRepository = purchaseRepository;
    }

    @Transactional(readOnly = true)
    public List<ProjectBudgetLine> lines(Long tenantId, Long projectId) {
        requireProject(tenantId, projectId);
        return lineRepository.findByProject(projectId, tenantId);
    }

    @Transactional
    public ProjectBudgetLine create(Long tenantId, Long projectId, LineRequest request) {
        Project project = requireProject(tenantId, projectId);
        ProjectBudgetLine line = new ProjectBudgetLine();
        line.setTenant(project.getTenant());
        line.setProject(project);
        line.setCreatedAt(LocalDateTime.now());
        apply(line, request);
        return lineRepository.save(line);
    }

    @Transactional
    public ProjectBudgetLine update(Long tenantId, Long projectId, Long lineId, LineRequest request) {
        ProjectBudgetLine line = requireLine(tenantId, projectId, lineId);
        apply(line, request);
        return line;
    }

    @Transactional
    public void delete(Long tenantId, Long projectId, Long lineId) {
        ProjectBudgetLine line = requireLine(tenantId, projectId, lineId);
        if (timesheetRepository.countByBudgetLine(lineId) > 0 || jobMaterialRepository.countByBudgetLine(lineId) > 0
            || purchaseRepository.countByBudgetLine(lineId) > 0) {
            throw new IllegalStateException("Riville on kirjattu kustannuksia. Siirrä ne ensin toiselle riville.");
        }
        lineRepository.delete(line);
    }

    /** Books hours to a line, or takes them off any line when lineId is null. */
    @Transactional
    public void bookTimesheet(Long tenantId, Long projectId, Long entryId, Long lineId) {
        TimesheetEntry entry = timesheetRepository.findByIdAndTenantId(entryId, tenantId)
            .filter(found -> found.getProject().getId().equals(projectId))
            .orElseThrow(() -> new IllegalArgumentException("Tuntikirjausta ei löydy"));
        entry.setBudgetLine(lineOrNull(tenantId, projectId, lineId));
    }

    /** Books a material line to a budget line, or takes it off any line when lineId is null. */
    @Transactional
    public void bookMaterial(Long tenantId, Long projectId, Long jobMaterialId, Long lineId) {
        JobMaterial material = jobMaterialRepository.findByIdAndTenantId(jobMaterialId, tenantId)
            .filter(found -> found.getProject().getId().equals(projectId))
            .orElseThrow(() -> new IllegalArgumentException("Materiaaliriviä ei löydy"));
        material.setBudgetLine(lineOrNull(tenantId, projectId, lineId));
    }

    /** The line a new booking goes to; null when none was chosen. */
    @Transactional(readOnly = true)
    public ProjectBudgetLine lineOrNull(Long tenantId, Long projectId, Long lineId) {
        if (lineId == null) return null;
        return requireLine(tenantId, projectId, lineId);
    }

    /** Supplier invoice amounts booked to the project, newest first. */
    @Transactional(readOnly = true)
    public List<PurchaseLine> purchases(Long tenantId, Long projectId) {
        requireProject(tenantId, projectId);
        return purchaseRepository.findByProject(projectId, tenantId).stream()
            .map(allocation -> new PurchaseLine(allocation.getId(), allocation.getPurchaseInvoice().getId(),
                allocation.getPurchaseInvoice().getSupplierName(), allocation.getPurchaseInvoice().getInvoiceNumber(),
                allocation.getPurchaseInvoice().getInvoiceDate(),
                allocation.getBudgetLine() == null ? null : allocation.getBudgetLine().getCode(),
                allocation.getAmount(), allocation.getDescription()))
            .sorted(java.util.Comparator.comparing(PurchaseLine::invoiceDate).reversed())
            .toList();
    }

    @Transactional(readOnly = true)
    public CostReport report(Long tenantId, Long projectId) {
        requireProject(tenantId, projectId);
        List<ProjectBudgetLine> lines = lineRepository.findByProject(projectId, tenantId);
        Map<Long, Actual> actuals = new LinkedHashMap<>();
        lines.forEach(line -> actuals.put(line.getId(), new Actual()));
        Actual unbooked = new Actual();

        Map<Long, BigDecimal> personCosts = workforce.hourlyCosts(tenantId);
        for (TimesheetEntry entry : timesheetRepository.findByProjectAndTenant(projectId, tenantId)) {
            Actual target = entry.getBudgetLine() == null ? unbooked : actuals.get(entry.getBudgetLine().getId());
            BigDecimal hours = orZero(entry.getTotalHours());
            BigDecimal rate = com.erp.backend.jobs.JobHub.costRate(entry, personCosts);
            target.hours = target.hours.add(hours);
            target.labour = target.labour.add(hours.multiply(rate));
        }
        for (JobMaterial material : jobMaterialRepository.findByProjectAndTenant(projectId, tenantId)) {
            Actual target = material.getBudgetLine() == null ? unbooked : actuals.get(material.getBudgetLine().getId());
            BigDecimal unitCost = material.getUnitCost() != null ? material.getUnitCost()
                : orZero(material.getMaterial().getPurchasePrice());
            target.material = target.material.add(orZero(material.getQuantity()).multiply(unitCost));
        }

        for (PurchaseAllocation purchase : purchaseRepository.findByProject(projectId, tenantId)) {
            Actual target = purchase.getBudgetLine() == null ? unbooked : actuals.get(purchase.getBudgetLine().getId());
            target.purchases = target.purchases.add(purchase.getAmount());
        }

        // Costs added by hand on the job (Lisää kustannus) have no budget line.
        for (com.erp.backend.jobs.JobRows.Cost cost : jobCosts.findByProjectIdOrderByCostDateDescIdDesc(projectId)) {
            unbooked.purchases = unbooked.purchases.add(cost.getAmount());
        }

        List<LineReport> rows = new ArrayList<>();
        BigDecimal budgetTotal = BigDecimal.ZERO;
        BigDecimal actualTotal = unbooked.total();
        for (ProjectBudgetLine line : lines) {
            Actual actual = actuals.get(line.getId());
            budgetTotal = budgetTotal.add(line.getBudgetAmount());
            actualTotal = actualTotal.add(actual.total());
            rows.add(new LineReport(line.getId(), line.getCode(), line.getName(), line.getCostType().name(),
                money(line.getBudgetAmount()), line.getBudgetHours(), money(actual.total()), actual.hours,
                money(line.getBudgetAmount().subtract(actual.total())), percent(actual.total(), line.getBudgetAmount())));
        }

        BigDecimal invoicedNet = invoiceRepository.findByTenantId(tenantId).stream()
            .filter(invoice -> invoice.getProject() != null && Objects.equals(invoice.getProject().getId(), projectId))
            .filter(invoice -> invoice.getStatus() != InvoiceStatus.DRAFT)
            .map(Invoice::getSubtotal)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new CostReport(projectId, rows, money(unbooked.total()), unbooked.hours, money(budgetTotal),
            money(actualTotal), money(budgetTotal.subtract(actualTotal)), percent(actualTotal, budgetTotal),
            money(invoicedNet), money(invoicedNet.subtract(actualTotal)));
    }

    private void apply(ProjectBudgetLine line, LineRequest request) {
        String code = request.code() == null ? "" : request.code().trim();
        String name = request.name() == null ? "" : request.name().trim();
        if (code.isEmpty()) throw new IllegalArgumentException("Koodi puuttuu");
        if (code.length() > 20) throw new IllegalArgumentException("Koodi saa olla enintään 20 merkkiä");
        if (name.isEmpty()) throw new IllegalArgumentException("Nimi puuttuu");
        if (request.costType() == null) throw new IllegalArgumentException("Valitse kustannuslaji");
        if (request.budgetAmount() == null || request.budgetAmount().signum() < 0) {
            throw new IllegalArgumentException("Budjetin on oltava 0 € tai enemmän");
        }
        if (request.budgetHours() != null && request.budgetHours().signum() < 0) {
            throw new IllegalArgumentException("Tuntibudjetti ei voi olla negatiivinen");
        }
        line.setCode(code);
        line.setName(name);
        line.setCostType(request.costType());
        line.setBudgetAmount(money(request.budgetAmount()));
        line.setBudgetHours(request.costType() == CostType.LABOUR ? request.budgetHours() : null);
    }

    private Project requireProject(Long tenantId, Long projectId) {
        return projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
    }

    private ProjectBudgetLine requireLine(Long tenantId, Long projectId, Long lineId) {
        return lineRepository.findInProject(lineId, projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Budjettiriviä ei löydy tältä työltä"));
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** Share of budget used, in whole percent; null when there is no budget to compare with. */
    private static Integer percent(BigDecimal actual, BigDecimal budget) {
        if (budget == null || budget.signum() == 0) return null;
        return actual.multiply(BigDecimal.valueOf(100)).divide(budget, 0, RoundingMode.HALF_UP).intValue();
    }

    private static final class Actual {
        BigDecimal hours = BigDecimal.ZERO;
        BigDecimal labour = BigDecimal.ZERO;
        BigDecimal material = BigDecimal.ZERO;
        BigDecimal purchases = BigDecimal.ZERO;

        BigDecimal total() {
            return labour.add(material).add(purchases);
        }
    }

    public record PurchaseLine(Long id, Long purchaseInvoiceId, String supplierName, String invoiceNumber,
                               java.time.LocalDate invoiceDate, String budgetLineCode, BigDecimal amount, String description) {
    }

    public record LineRequest(String code, String name, CostType costType, BigDecimal budgetAmount, BigDecimal budgetHours) {
    }

    public record LineReport(Long id, String code, String name, String costType, BigDecimal budget, BigDecimal budgetHours,
                             BigDecimal actual, BigDecimal actualHours, BigDecimal remaining, Integer usedPercent) {
    }

    public record CostReport(Long projectId, List<LineReport> lines, BigDecimal unbookedActual, BigDecimal unbookedHours,
                             BigDecimal budgetTotal, BigDecimal actualTotal, BigDecimal remainingTotal, Integer usedPercent,
                             BigDecimal invoicedNet, BigDecimal marginToDate) {
    }
}
