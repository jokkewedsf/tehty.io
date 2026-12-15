package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.ExtraWork;
import com.erp.backend.entities.InvoiceLine;
import com.erp.backend.entities.ProjectInstalment;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.enums.BillingMode;
import com.erp.backend.enums.ExtraWorkStatus;
import com.erp.backend.enums.InvoiceLineKind;
import com.erp.backend.repositories.ExtraWorkRepository;
import com.erp.backend.repositories.ProjectInstalmentRepository;
import com.erp.backend.repositories.PurchaseAllocationRepository;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.LocalDate;
import java.util.List;

@Service
public class InvoiceService {

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;


    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private final InvoiceRepository invoiceRepository;
    private final ProjectRepository projectRepository;
    private final JobMaterialRepository jobMaterialRepository;
    private final TimesheetService timesheetService;
    private final TenantRepository tenantRepository;
    private final PurchaseAllocationRepository purchaseRepository;
    private final ExtraWorkRepository extraWorkRepository;
    private final ProjectInstalmentRepository instalmentRepository;

    public InvoiceService(InvoiceRepository invoiceRepository,
                          ProjectRepository projectRepository,
                          JobMaterialRepository jobMaterialRepository,
                          TimesheetService timesheetService,
                          TenantRepository tenantRepository,
                          PurchaseAllocationRepository purchaseRepository,
                          ExtraWorkRepository extraWorkRepository,
                          ProjectInstalmentRepository instalmentRepository) {
        this.invoiceRepository = invoiceRepository;
        this.projectRepository = projectRepository;
        this.jobMaterialRepository = jobMaterialRepository;
        this.timesheetService = timesheetService;
        this.tenantRepository = tenantRepository;
        this.purchaseRepository = purchaseRepository;
        this.extraWorkRepository = extraWorkRepository;
        this.instalmentRepository = instalmentRepository;
    }

    @Transactional(readOnly = true)
    public List<Invoice> findByTenant(Long tenantId) {
        return invoiceRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Invoice findById(Long tenantId, Long invoiceId) {
        return invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Laskua ei löydy"));
    }

    /**
     * What the job's next invoice would contain, without saving anything. Time-and-material jobs bill
     * unbilled hours and materials; every job bills approved extra work and supplier invoice rows marked
     * to be billed on. Fixed-price jobs bill their contract by payment schedule instead (see invoiceInstalment).
     */
    @Transactional(readOnly = true)
    public Pending pendingForProject(Long tenantId, Long projectId) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        boolean timeAndMaterial = project.getBillingMode() != BillingMode.FIXED_PRICE;
        List<TimesheetEntry> hours = timeAndMaterial
            ? timesheetService.findByProject(tenantId, projectId).stream().filter(entry -> entry.getInvoice() == null && !entry.isBilledOutside()).toList()
            : List.of();
        List<JobMaterial> materials = timeAndMaterial
            ? jobMaterialRepository.findByProjectAndTenant(projectId, tenantId).stream().filter(line -> line.getInvoice() == null && !line.isBilledOutside()).toList()
            : List.of();
        List<PurchaseAllocation> purchases = purchaseRepository.findByProject(projectId, tenantId).stream()
            .filter(allocation -> allocation.isBillable() && allocation.getInvoice() == null && !allocation.isBilledOutside()).toList();
        List<ExtraWork> extras = extraWorkRepository.findByProject(projectId, tenantId).stream()
            .filter(work -> work.getStatus() == ExtraWorkStatus.APPROVED && work.getInvoice() == null && work.getAmount() != null)
            .toList();

        List<InvoiceLine> lines = new ArrayList<>();
        Map<String, List<TimesheetEntry>> byWorkType = new LinkedHashMap<>();
        for (TimesheetEntry entry : hours) {
            String key = entry.getWorkType() == null ? "Työ|0" : entry.getWorkType().getName() + "|" + entry.getWorkType().getHourlyRate();
            byWorkType.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
        }
        byWorkType.values().forEach(group -> {
            BigDecimal total = group.stream().map(entry -> orZero(entry.getTotalHours())).reduce(BigDecimal.ZERO, BigDecimal::add);
            var workType = group.get(0).getWorkType();
            BigDecimal rate = workType == null ? BigDecimal.ZERO : orZero(workType.getHourlyRate());
            InvoiceLine line = InvoiceLine.of(InvoiceLineKind.LABOUR, workType == null ? "Työ" : "Työ: " + workType.getName(),
                total, "h", rate, total.multiply(rate));
            lines.add(line);
        });
        Map<String, List<JobMaterial>> byMaterial = new LinkedHashMap<>();
        for (JobMaterial material : materials) {
            byMaterial.computeIfAbsent(material.getMaterial().getId() + "|" + material.getUnitPrice(), k -> new ArrayList<>()).add(material);
        }
        byMaterial.values().forEach(group -> {
            BigDecimal quantity = group.stream().map(line -> orZero(line.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            var material = group.get(0).getMaterial();
            lines.add(InvoiceLine.of(InvoiceLineKind.MATERIAL, material.getName() + " (" + material.getSku() + ")",
                quantity, "kpl", group.get(0).getUnitPrice(), BigDecimal.ZERO));
        });
        for (PurchaseAllocation purchase : purchases) {
            BigDecimal price = purchase.getAmount().multiply(BigDecimal.ONE.add(orZero(purchase.getMarkupPercent())
                .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)));
            String text = purchase.getPurchaseInvoice().getSupplierName() + " " + purchase.getPurchaseInvoice().getInvoiceNumber()
                + (purchase.getDescription() != null ? ": " + purchase.getDescription()
                    : purchase.getPurchaseInvoice().getDescription() != null ? ": " + purchase.getPurchaseInvoice().getDescription() : "");
            lines.add(InvoiceLine.of(InvoiceLineKind.PURCHASE, text, BigDecimal.ONE, "erä", FinnishMoney.money(price), BigDecimal.ZERO));
        }
        for (ExtraWork work : extras) {
            BigDecimal share = work.getAmount().multiply(BigDecimal.valueOf(work.getWorkSharePercent()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            lines.add(InvoiceLine.of(InvoiceLineKind.EXTRA_WORK, "Lisätyö: " + work.getTitle(), BigDecimal.ONE, "erä",
                work.getAmount(), share));
        }
        return new Pending(project, hours, materials, purchases, extras, lines);
    }

    @Transactional
    public Invoice generateFromProject(Long tenantId, Long projectId) {
        Pending pending = pendingForProject(tenantId, projectId);
        if (pending.lines().isEmpty()) {
            throw new IllegalStateException(pending.project().getBillingMode() == BillingMode.FIXED_PRICE
                ? "Urakalla ei ole laskutettavia lisätöitä tai ostoja. Laskuta urakka maksuerinä."
                : "Työllä ei ole laskuttamattomia tunteja tai materiaaleja");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        Project project = pending.project();
        Invoice invoice = invoiceRepository.save(build(tenant, project, project.getCustomer(), pending.lines(), InvoiceStatus.SENT));
        pending.hours().forEach(entry -> entry.setInvoice(invoice));
        pending.materials().forEach(line -> line.setInvoice(invoice));
        pending.purchases().forEach(purchase -> purchase.setInvoice(invoice));
        pending.extras().forEach(work -> work.setInvoice(invoice));
        webhookEvents.invoiceCreated(invoice);
        return invoice;
    }

    /** Bills one instalment of a fixed-price job's payment schedule. */
    @Transactional
    public Invoice invoiceInstalment(Long tenantId, Long projectId, Long instalmentId) {
        ProjectInstalment instalment = instalmentRepository.findInProject(instalmentId, projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Maksuerää ei löydy"));
        if (instalment.getInvoice() != null) {
            throw new IllegalStateException("Maksuerä on jo laskutettu laskulla " + instalment.getInvoice().getNumber());
        }
        Project project = instalment.getProject();
        List<ProjectInstalment> schedule = instalmentRepository.findByProject(projectId, tenantId);
        int index = schedule.indexOf(instalment) + 1;
        int percent = project.getWorkSharePercent() == null ? 0 : project.getWorkSharePercent();
        BigDecimal share = instalment.getAmount().multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        InvoiceLine line = InvoiceLine.of(InvoiceLineKind.INSTALMENT,
            "Maksuerä " + index + "/" + schedule.size() + ": " + instalment.getName(), BigDecimal.ONE, "erä", instalment.getAmount(), share);
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        Invoice invoice = invoiceRepository.save(build(tenant, project, project.getCustomer(), List.of(line), InvoiceStatus.SENT));
        instalment.setInvoice(invoice);
        webhookEvents.invoiceCreated(invoice);
        return invoice;
    }

    @Transactional
    public Invoice markPaid(Long tenantId, Long invoiceId) {
        Invoice invoice = findById(tenantId, invoiceId);
        if (invoice.getStatus() == InvoiceStatus.DRAFT) throw new IllegalStateException("Luonnosta ei voi merkitä maksetuksi. Viimeistele lasku ensin.");
        boolean wasPaid = invoice.getStatus() == InvoiceStatus.PAID;
        invoice.setStatus(InvoiceStatus.PAID);
        if (!wasPaid) {
            invoice.setPaidAmount(invoice.getTotal());
            invoice.setPaidOn(LocalDate.now());
            webhookEvents.invoicePaid(invoice);
        }
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public Invoice update(Long tenantId, Long invoiceId, String status, LocalDate dueDate, String paymentTerms) {
        Invoice invoice = findById(tenantId, invoiceId);
        if (status != null && !status.isBlank()) {
            InvoiceStatus next = InvoiceStatus.valueOf(status.trim().toUpperCase());
            if (invoice.getStatus() == InvoiceStatus.DRAFT || next == InvoiceStatus.DRAFT) throw new IllegalStateException("Luonnoksen tila muuttuu vain viimeistelemällä.");
            if (next == InvoiceStatus.PAID && invoice.getStatus() != InvoiceStatus.PAID) webhookEvents.invoicePaid(invoice);
            invoice.setStatus(next);
        }
        if (dueDate != null) {
            invoice.setDueDate(dueDate);
        }
        if (paymentTerms != null && !paymentTerms.isBlank()) {
            invoice.setPaymentTerms(paymentTerms.trim());
        }
        return invoiceRepository.save(invoice);
    }

    /** A single work line and a single materials line; kept for callers that only know the two totals. */
    public Invoice build(Tenant tenant, Project project, Customer customer, BigDecimal labourNet, BigDecimal materialNet, InvoiceStatus status) {
        List<InvoiceLine> lines = new ArrayList<>();
        if (labourNet.signum() != 0) lines.add(InvoiceLine.of(InvoiceLineKind.LABOUR, "Työ", BigDecimal.ONE, "erä", labourNet, labourNet));
        if (materialNet.signum() != 0) lines.add(InvoiceLine.of(InvoiceLineKind.MATERIAL, "Materiaalit", BigDecimal.ONE, "erä", materialNet, BigDecimal.ZERO));
        return build(tenant, project, customer, lines, status);
    }

    /** An unsaved invoice from its lines. The work share of the lines drives the household tax credit. */
    public Invoice build(Tenant tenant, Project project, Customer customer, List<InvoiceLine> lines, InvoiceStatus status) {
        if (tenant.getIban() == null || tenant.getIban().isBlank()) {
            throw new IllegalStateException("Lisää yrityksen tilinumero asetuksiin ennen laskutusta");
        }
        if (tenant.getBusinessId() == null || tenant.getBusinessId().isBlank()) {
            throw new IllegalStateException("Lisää yrityksen Y-tunnus asetuksiin ennen laskutusta");
        }
        BigDecimal subtotal = FinnishMoney.money(lines.stream().map(InvoiceLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal labour = FinnishMoney.money(lines.stream().map(InvoiceLine::getWorkShare).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal material = FinnishMoney.money(subtotal.subtract(labour));
        BigDecimal vat = FinnishMoney.money(subtotal.multiply(FinnishMoney.VAT_RATE));
        BigDecimal total = FinnishMoney.money(subtotal.add(vat));
        boolean household = customer != null && customer.getType() == CustomerType.PRIVATE;
        long sequence = invoiceRepository.findByTenantId(tenant.getId()).stream()
            .map(Invoice::getNumber)
            .map(value -> value.replaceAll("\\D", ""))
            .filter(value -> !value.isBlank())
            .mapToLong(Long::parseLong)
            .max()
            .orElse(1040L) + 1;
        String number = "L-" + sequence;

        Invoice invoice = new Invoice();
        invoice.setTenant(tenant);
        invoice.setProject(project);
        invoice.setCustomer(customer);
        invoice.setNumber(number);
        invoice.setReferenceNumber(FinnishMoney.referenceNumber(String.valueOf(sequence)));
        invoice.setStatus(status);
        invoice.setIssueDate(LocalDate.now());
        // The customer's own payment term wins over the company's.
        int termDays = customer != null && customer.getPaymentTermDays() != null ? customer.getPaymentTermDays() : tenant.getPaymentTermDays();
        invoice.setDueDate(LocalDate.now().plusDays(termDays));
        invoice.setPaymentTerms(CompanyService.paymentTerms(termDays));
        if (companySettings != null) invoice.setLateInterest(companySettings.get(tenant.getId()).invoicing().lateInterest());
        invoice.setLabourNet(labour);
        invoice.setMaterialNet(material);
        invoice.setSubtotal(subtotal);
        invoice.setVat(vat);
        invoice.setTotal(total);
        invoice.setHouseholdCredit(household ? FinnishMoney.householdCredit(labour) : FinnishMoney.money(BigDecimal.ZERO));
        invoice.setSellerName(tenant.getName());
        invoice.setSellerBusinessId(tenant.getBusinessId());
        invoice.setSellerAddress(tenant.postalAddress());
        invoice.setSellerEmail(tenant.getEmail());
        invoice.setSellerPhone(tenant.getPhone());
        invoice.setSellerIban(tenant.getIban());
        invoice.setSellerBic(tenant.getBic());
        for (int i = 0; i < lines.size(); i++) {
            InvoiceLine line = lines.get(i);
            line.setInvoice(invoice);
            line.setPosition(i + 1);
            invoice.getLines().add(line);
        }
        return invoice;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** What the next job invoice would bill, and the rows it would mark as billed. */
    public record Pending(Project project, List<TimesheetEntry> hours, List<JobMaterial> materials,
                          List<PurchaseAllocation> purchases, List<ExtraWork> extras, List<InvoiceLine> lines) {
    }
}
