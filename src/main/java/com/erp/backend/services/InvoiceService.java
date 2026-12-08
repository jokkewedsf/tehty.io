package com.erp.backend.services;

import com.erp.backend.entities.Customer;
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
import java.time.LocalDate;
import java.util.List;

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final ProjectRepository projectRepository;
    private final JobMaterialRepository jobMaterialRepository;
    private final TimesheetService timesheetService;
    private final TenantRepository tenantRepository;

    public InvoiceService(InvoiceRepository invoiceRepository,
                          ProjectRepository projectRepository,
                          JobMaterialRepository jobMaterialRepository,
                          TimesheetService timesheetService,
                          TenantRepository tenantRepository) {
        this.invoiceRepository = invoiceRepository;
        this.projectRepository = projectRepository;
        this.jobMaterialRepository = jobMaterialRepository;
        this.timesheetService = timesheetService;
        this.tenantRepository = tenantRepository;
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

    @Transactional
    public Invoice generateFromProject(Long tenantId, Long projectId) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        // Only what has not been invoiced yet, so pressing the button twice cannot bill the same hours twice.
        List<TimesheetEntry> entries = timesheetService.findByProject(tenantId, projectId).stream()
            .filter(entry -> entry.getInvoice() == null).toList();
        List<JobMaterial> lines = jobMaterialRepository.findByProjectAndTenant(projectId, tenantId).stream()
            .filter(line -> line.getInvoice() == null).toList();
        if (entries.isEmpty() && lines.isEmpty()) {
            throw new IllegalStateException("Työllä ei ole laskuttamattomia tunteja tai materiaaleja");
        }

        BigDecimal labour = entries.stream()
            .map(entry -> {
                BigDecimal hours = entry.getTotalHours() == null ? BigDecimal.ZERO : entry.getTotalHours();
                BigDecimal rate = entry.getWorkType() == null || entry.getWorkType().getHourlyRate() == null
                    ? BigDecimal.ZERO : entry.getWorkType().getHourlyRate();
                return hours.multiply(rate);
            })
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal materials = lines.stream()
            .map(line -> line.getQuantity().multiply(line.getUnitPrice()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        Invoice invoice = invoiceRepository.save(build(tenant, project, project.getCustomer(), labour, materials, InvoiceStatus.SENT));
        entries.forEach(entry -> entry.setInvoice(invoice));
        lines.forEach(line -> line.setInvoice(invoice));
        return invoice;
    }

    @Transactional
    public Invoice markPaid(Long tenantId, Long invoiceId) {
        Invoice invoice = findById(tenantId, invoiceId);
        invoice.setStatus(InvoiceStatus.PAID);
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public Invoice update(Long tenantId, Long invoiceId, String status, LocalDate dueDate, String paymentTerms) {
        Invoice invoice = findById(tenantId, invoiceId);
        if (status != null && !status.isBlank()) {
            invoice.setStatus(InvoiceStatus.valueOf(status.trim().toUpperCase()));
        }
        if (dueDate != null) {
            invoice.setDueDate(dueDate);
        }
        if (paymentTerms != null && !paymentTerms.isBlank()) {
            invoice.setPaymentTerms(paymentTerms.trim());
        }
        return invoiceRepository.save(invoice);
    }

    public Invoice build(Tenant tenant, Project project, Customer customer, BigDecimal labourNet, BigDecimal materialNet, InvoiceStatus status) {
        if (tenant.getIban() == null || tenant.getIban().isBlank()) {
            throw new IllegalStateException("Lisää yrityksen tilinumero asetuksiin ennen laskutusta");
        }
        if (tenant.getBusinessId() == null || tenant.getBusinessId().isBlank()) {
            throw new IllegalStateException("Lisää yrityksen Y-tunnus asetuksiin ennen laskutusta");
        }
        BigDecimal labour = FinnishMoney.money(labourNet);
        BigDecimal material = FinnishMoney.money(materialNet);
        BigDecimal subtotal = FinnishMoney.money(labour.add(material));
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
        invoice.setDueDate(LocalDate.now().plusDays(tenant.getPaymentTermDays()));
        invoice.setPaymentTerms(CompanyService.paymentTerms(tenant.getPaymentTermDays()));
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
        return invoice;
    }
}
