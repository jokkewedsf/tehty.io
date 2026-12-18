package com.erp.backend.services;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectBudgetLine;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.entities.PurchaseInvoice;
import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseInvoiceRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Supplier invoices (ostolaskut) and how their net amounts are split over projects.
 * Amounts are without VAT; VAT is recorded for reference and is not a project cost.
 */
@Service
public class PurchaseInvoiceService {

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;


    private final PurchaseInvoiceRepository invoiceRepository;
    private final TenantRepository tenantRepository;
    private final ProjectRepository projectRepository;
    private final ProjectBudgetService budgetService;

    public PurchaseInvoiceService(PurchaseInvoiceRepository invoiceRepository,
                                  TenantRepository tenantRepository,
                                  ProjectRepository projectRepository,
                                  ProjectBudgetService budgetService) {
        this.invoiceRepository = invoiceRepository;
        this.tenantRepository = tenantRepository;
        this.projectRepository = projectRepository;
        this.budgetService = budgetService;
    }

    @Transactional(readOnly = true)
    public List<PurchaseInvoice> list(Long tenantId) {
        return invoiceRepository.findByTenant(tenantId);
    }

    @Transactional(readOnly = true)
    public PurchaseInvoice get(Long tenantId, Long invoiceId) {
        PurchaseInvoice invoice = require(tenantId, invoiceId);
        invoice.getAllocations().size();
        return invoice;
    }

    @Transactional
    public PurchaseInvoice create(Long tenantId, InvoiceRequest request) {
        Tenant tenant = tenantRepository.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setTenant(tenant);
        invoice.setCreatedAt(LocalDateTime.now());
        apply(tenantId, invoice, request);
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public PurchaseInvoice update(Long tenantId, Long invoiceId, InvoiceRequest request) {
        PurchaseInvoice invoice = require(tenantId, invoiceId);
        apply(tenantId, invoice, request);
        if (invoice.allocatedAmount().compareTo(invoice.getNetAmount()) > 0) {
            throw new IllegalArgumentException("Laskulle on kohdistettu " + euro(invoice.allocatedAmount())
                + ". Poista kohdistuksia ennen kuin pienennät summaa.");
        }
        return invoice;
    }

    @Transactional
    public void delete(Long tenantId, Long invoiceId) {
        invoiceRepository.delete(require(tenantId, invoiceId));
    }

    @Transactional
    public PurchaseInvoice allocate(Long tenantId, Long invoiceId, AllocationRequest request) {
        PurchaseInvoice invoice = require(tenantId, invoiceId);
        if (request.projectId() == null) throw new IllegalArgumentException("Valitse työ");
        Project project = projectRepository.findByIdAndTenantId(request.projectId(), tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        ProjectBudgetLine line = budgetService.lineOrNull(tenantId, project.getId(), request.budgetLineId());

        if (request.amount() == null || request.amount().signum() <= 0) {
            throw new IllegalArgumentException("Kohdistettavan summan on oltava yli 0 €");
        }
        BigDecimal amount = money(request.amount());
        BigDecimal remaining = invoice.getNetAmount().subtract(invoice.allocatedAmount());
        if (amount.compareTo(remaining) > 0) {
            throw new IllegalArgumentException("Kohdistus ylittää laskun summan. Kohdistamatta on " + euro(remaining) + ".");
        }

        PurchaseAllocation allocation = new PurchaseAllocation();
        allocation.setTenant(invoice.getTenant());
        allocation.setPurchaseInvoice(invoice);
        allocation.setProject(project);
        allocation.setBudgetLine(line);
        allocation.setAmount(amount);
        allocation.setDescription(trimToNull(request.description()));
        applyBilling(allocation, request.billable(), request.markupPercent());
        invoice.getAllocations().add(allocation);
        return invoice;
    }

    /** Whether an allocated amount is billed on to the customer, and with what markup. */
    @Transactional
    public PurchaseInvoice setBilling(Long tenantId, Long invoiceId, Long allocationId, Boolean billable, BigDecimal markupPercent) {
        PurchaseInvoice invoice = require(tenantId, invoiceId);
        PurchaseAllocation allocation = invoice.getAllocations().stream()
            .filter(item -> item.getId().equals(allocationId)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Kohdistusta ei löydy"));
        if (allocation.getInvoice() != null) {
            throw new IllegalStateException("Rivi on jo laskutettu asiakkaalta laskulla " + allocation.getInvoice().getNumber());
        }
        applyBilling(allocation, billable, markupPercent);
        return invoice;
    }

    private void applyBilling(PurchaseAllocation allocation, Boolean billable, BigDecimal markupPercent) {
        // Without a markup of its own, a billed-on cost takes the job's customer's default margin.
        BigDecimal customerMargin = allocation.getProject() == null || allocation.getProject().getCustomer() == null ? null
            : allocation.getProject().getCustomer().getPurchaseMarginPercent();
        // Then the company's default margin (Asetukset > Laskutus); the job's own value always wins.
        BigDecimal companyMargin = companySettings == null || allocation.getTenant() == null ? null
            : companySettings.get(allocation.getTenant().getId()).invoicing().purchaseMarginPercent();
        // A customer may count its margin as a share of the sales price (kate) rather than on top of cost (lisä):
        // a 20 % margin is then a 25 % markup.
        var customer = allocation.getProject() == null ? null : allocation.getProject().getCustomer();
        if (customer != null) customerMargin = com.erp.backend.jobs.ProjectDetails.asMarkup(customerMargin, customer.getMarginMethod());
        // The job's own margin (Työn tiedot > Laskutus) comes before the customer's.
        var job = allocation.getProject();
        if (job != null && job.getPurchaseMarginPercent() != null) {
            customerMargin = com.erp.backend.jobs.ProjectDetails.asMarkup(job.getPurchaseMarginPercent(), job.getMarginMethod());
        }
        BigDecimal markup = markupPercent != null ? markupPercent
            : Boolean.TRUE.equals(billable) && customerMargin != null ? customerMargin
            : Boolean.TRUE.equals(billable) && companyMargin != null ? companyMargin : BigDecimal.ZERO;
        if (markup.signum() < 0 || markup.compareTo(BigDecimal.valueOf(500)) > 0) {
            throw new IllegalArgumentException("Katteen on oltava 0–500 %");
        }
        allocation.setBillable(Boolean.TRUE.equals(billable));
        allocation.setMarkupPercent(markup.setScale(2, RoundingMode.HALF_UP));
    }

    @Transactional
    public PurchaseInvoice removeAllocation(Long tenantId, Long invoiceId, Long allocationId) {
        PurchaseInvoice invoice = require(tenantId, invoiceId);
        PurchaseAllocation target = invoice.getAllocations().stream()
            .filter(allocation -> allocation.getId().equals(allocationId)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Kohdistusta ei löydy"));
        if (target.getInvoice() != null) {
            throw new IllegalStateException("Rivi on jo laskutettu asiakkaalta laskulla " + target.getInvoice().getNumber());
        }
        invoice.getAllocations().remove(target);
        return invoice;
    }

    private void apply(Long tenantId, PurchaseInvoice invoice, InvoiceRequest request) {
        String supplier = required(request.supplierName(), "Toimittaja puuttuu");
        if (!"PAID".equals(invoice.getPaymentStatus())) {
            invoice.setSupplierIban(com.erp.backend.payments.PurchasePayments.cleanIban(request.supplierIban()));
            invoice.setSupplierBic(com.erp.backend.payments.PurchasePayments.cleanBic(request.supplierBic()));
            invoice.setPaymentReference(com.erp.backend.payments.PurchasePayments.cleanReference(request.paymentReference()));
        }
        String businessId = trimToNull(request.supplierBusinessId());
        if (businessId != null && !FinnishBusinessId.isValid(businessId)) {
            throw new IllegalArgumentException("Toimittajan Y-tunnus ei ole kelvollinen");
        }
        String number = required(request.invoiceNumber(), "Laskun numero puuttuu");
        if (number.length() > 50) throw new IllegalArgumentException("Laskun numero saa olla enintään 50 merkkiä");
        if (request.invoiceDate() == null) throw new IllegalArgumentException("Laskun päivä puuttuu");
        if (request.dueDate() != null && request.dueDate().isBefore(request.invoiceDate())) {
            throw new IllegalArgumentException("Eräpäivä ei voi olla ennen laskun päivää");
        }
        if (request.netAmount() == null || request.netAmount().signum() <= 0) {
            throw new IllegalArgumentException("Veroton summa on oltava yli 0 €");
        }
        BigDecimal vat = request.vatAmount() == null ? BigDecimal.ZERO : request.vatAmount();
        if (vat.signum() < 0) throw new IllegalArgumentException("ALV ei voi olla negatiivinen");
        if (request.reverseCharge() && vat.signum() != 0) {
            throw new IllegalArgumentException("Käännetyn verovelvollisuuden laskulla ei ole arvonlisäveroa");
        }

        String key = businessId != null ? businessId : supplier.toLowerCase(Locale.ROOT);
        invoiceRepository.findDuplicate(tenantId, key, number)
            .filter(other -> !other.getId().equals(invoice.getId()))
            .ifPresent(other -> { throw new IllegalStateException("Toimittajan lasku " + number + " on jo kirjattu"); });

        invoice.setSupplierName(supplier);
        invoice.setSupplierBusinessId(businessId);
        invoice.setSupplierKey(key);
        invoice.setInvoiceNumber(number);
        invoice.setInvoiceDate(request.invoiceDate());
        invoice.setDueDate(request.dueDate());
        invoice.setNetAmount(money(request.netAmount()));
        invoice.setVatAmount(money(vat));
        invoice.setReverseCharge(request.reverseCharge());
        invoice.setDescription(trimToNull(request.description()));
    }

    private PurchaseInvoice require(Long tenantId, Long invoiceId) {
        return invoiceRepository.findByIdAndTenantId(invoiceId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Ostolaskua ei löydy"));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String euro(BigDecimal value) {
        return String.format(Locale.forLanguageTag("fi-FI"), "%,.2f €", value);
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record InvoiceRequest(String supplierName, String supplierBusinessId, String invoiceNumber, LocalDate invoiceDate,
                                 LocalDate dueDate, BigDecimal netAmount, BigDecimal vatAmount, boolean reverseCharge,
                                 String description, String supplierIban, String supplierBic, String paymentReference) {
    }

    public record AllocationRequest(Long projectId, Long budgetLineId, BigDecimal amount, String description,
                                    Boolean billable, BigDecimal markupPercent) {
    }
}
