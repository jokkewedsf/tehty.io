package com.erp.backend.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.InvoiceLine;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.InvoiceLineKind;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ExtraWorkRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseAllocationRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;

/**
 * The invoice editor (Laskut > Uusi lasku): a draft invoice for a customer whose rows the office edits
 * (product code, quantity, unit, price, discount %, comment rows), filled from one or more jobs
 * ("Hae tiedot projektista", a combined invoice). Job rows added to a draft are reserved for it, so
 * they cannot be billed twice; deleting the draft releases them. A draft gets its invoice number and
 * reference only when it is finished.
 */
@Service
public class InvoiceDrafts {

    public record LineInput(String kind, String productCode, String description, BigDecimal quantity, String unit, BigDecimal unitPrice,
                            BigDecimal discountPercent) {
    }

    public record DraftInput(Long customerId, String vatMode, String buyerReference, BigDecimal lateInterest, String extraText, LocalDate dueDate,
                             String tradeName) {
    }

    private static final Set<String> MANUAL_KINDS = Set.of("LABOUR", "MATERIAL", "COMMENT");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final InvoiceRepository invoices;
    private final InvoiceService invoiceService;
    private final CustomerRepository customers;
    private final ProjectRepository projects;
    private final TenantRepository tenants;
    private final TimesheetEntryRepository hours;
    private final JobMaterialRepository materials;
    private final PurchaseAllocationRepository purchases;
    private final ExtraWorkRepository extras;

    @Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;

    @Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;

    public InvoiceDrafts(InvoiceRepository invoices, InvoiceService invoiceService, CustomerRepository customers, ProjectRepository projects,
                         TenantRepository tenants, TimesheetEntryRepository hours, JobMaterialRepository materials,
                         PurchaseAllocationRepository purchases, ExtraWorkRepository extras) {
        this.invoices = invoices;
        this.invoiceService = invoiceService;
        this.customers = customers;
        this.projects = projects;
        this.tenants = tenants;
        this.hours = hours;
        this.materials = materials;
        this.purchases = purchases;
        this.extras = extras;
    }

    @Transactional
    public Invoice create(Long tenantId, Long customerId, Long projectId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        Project project = projectId == null ? null : projects.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        Customer customer = customerId != null ? customer(tenantId, customerId) : project != null ? project.getCustomer() : null;
        if (customer == null) throw new IllegalArgumentException("Valitse asiakas");
        Invoice draft = invoiceService.build(tenant, project, customer, List.of(), InvoiceStatus.DRAFT);
        draft.setNumber(draftNumber());
        draft.setReferenceNumber("");
        // The customer's VAT treatment (e.g. reverse charge for a construction company) is the default; it can be changed on the draft.
        draft.setVatMode("REVERSE_CHARGE".equals(customer.getVatMode()) ? "REVERSE_CHARGE" : "NORMAL");
        draft = invoices.save(draft);
        if (project != null) addJob(tenantId, draft.getId(), project.getId());
        return draft;
    }

    /** Adds a job's not-yet-invoiced rows (hours, materials, extra work, billed-on costs) to the draft. */
    @Transactional
    public Invoice addJob(Long tenantId, Long invoiceId, Long projectId) {
        Invoice draft = draft(tenantId, invoiceId);
        InvoiceService.Pending pending = invoiceService.pendingForProject(tenantId, projectId);
        if (pending.lines().isEmpty()) throw new IllegalStateException("Työllä " + pending.project().getCode() + " ei ole laskuttamatonta.");
        if (draft.getProject() == null) draft.setProject(pending.project());
        // Laskutusviite: the job's buyer reference goes on its invoice unless one is already there.
        if ((draft.getBuyerReference() == null || draft.getBuyerReference().isBlank()) && pending.project().getBuyerReference() != null) {
            draft.setBuyerReference(pending.project().getBuyerReference());
        }
        boolean combined = !pending.project().getId().equals(draft.getProject().getId())
            || draft.getLines().stream().anyMatch((l) -> l.getKind() != InvoiceLineKind.COMMENT);
        if (combined || !draft.getLines().isEmpty()) {
            append(draft, InvoiceLine.of(InvoiceLineKind.COMMENT, pending.project().getCode() + " " + pending.project().getName(),
                BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO));
        }
        for (InvoiceLine line : pending.lines()) append(draft, line);
        pending.hours().forEach((e) -> e.setInvoice(draft));
        pending.materials().forEach((m) -> m.setInvoice(draft));
        pending.purchases().forEach((p) -> p.setInvoice(draft));
        pending.extras().forEach((w) -> w.setInvoice(draft));
        recalculate(draft);
        return invoices.save(draft);
    }

    @Transactional
    public Invoice addLine(Long tenantId, Long invoiceId, LineInput input) {
        Invoice draft = draft(tenantId, invoiceId);
        InvoiceLine line = new InvoiceLine();
        line.setManual(true);
        apply(line, input, true);
        append(draft, line);
        recalculate(draft);
        return invoices.save(draft);
    }

    @Transactional
    public Invoice updateLine(Long tenantId, Long invoiceId, Long lineId, LineInput input) {
        Invoice draft = draft(tenantId, invoiceId);
        InvoiceLine line = line(draft, lineId);
        apply(line, input, line.isManual());
        recalculate(draft);
        return invoices.save(draft);
    }

    /** Removes a row. A job row goes back to the job as not invoiced only when the whole draft is deleted, so job rows can't be removed one by one. */
    @Transactional
    public Invoice deleteLine(Long tenantId, Long invoiceId, Long lineId) {
        Invoice draft = draft(tenantId, invoiceId);
        InvoiceLine line = line(draft, lineId);
        if (!line.isManual() && line.getKind() != InvoiceLineKind.COMMENT) {
            throw new IllegalStateException("Työltä haettua riviä ei voi poistaa yksin. Poista luonnos, jolloin työn rivit palaavat laskuttamattomiksi, tai muuta riville 0 € alennuksella 100 %.");
        }
        draft.getLines().remove(line);
        renumber(draft);
        recalculate(draft);
        return invoices.save(draft);
    }

    @Transactional
    public Invoice updateDraft(Long tenantId, Long invoiceId, DraftInput input) {
        Invoice draft = draft(tenantId, invoiceId);
        if (input.customerId() != null) draft.setCustomer(customer(tenantId, input.customerId()));
        if (input.vatMode() != null) {
            if (!Set.of("NORMAL", "REVERSE_CHARGE").contains(input.vatMode())) throw new IllegalArgumentException("ALV-käsittely ei kelpaa");
            draft.setVatMode(input.vatMode());
        }
        if (input.buyerReference() != null) draft.setBuyerReference(limit(input.buyerReference(), 70));
        if (input.lateInterest() != null) {
            if (input.lateInterest().signum() < 0 || input.lateInterest().compareTo(BigDecimal.valueOf(50)) > 0) throw new IllegalArgumentException("Viivästyskorko 0–50 %");
            draft.setLateInterest(input.lateInterest());
        }
        if (input.extraText() != null) draft.setExtraText(limit(input.extraText(), 1000));
        if (input.tradeName() != null) {
            // An auxiliary trade name (aputoiminimi) is shown with the company's own name, which stays the legal seller.
            String legal = draft.getTenant().getName();
            String trade = input.tradeName().strip();
            if (trade.isEmpty()) {
                draft.setSellerName(legal);
            } else {
                if (companySettings == null || !companySettings.get(tenantId).invoicing().tradeNames().contains(trade)) {
                    throw new IllegalArgumentException("Aputoiminimeä ei ole asetuksissa");
                }
                draft.setSellerName(trade + " (" + legal + ")");
            }
        }
        if (input.dueDate() != null) {
            if (input.dueDate().isBefore(LocalDate.now())) throw new IllegalArgumentException("Eräpäivä ei voi olla menneisyydessä");
            draft.setDueDate(input.dueDate());
            long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), input.dueDate());
            draft.setPaymentTerms(CompanyService.paymentTerms((int) days));
        }
        recalculate(draft);
        return invoices.save(draft);
    }

    /** Gives the draft its invoice number and reference and makes it a sent invoice. */
    @Transactional
    public Invoice finish(Long tenantId, Long invoiceId) {
        Invoice draft = draft(tenantId, invoiceId);
        if (draft.getLines().stream().noneMatch((l) -> l.getKind() != InvoiceLineKind.COMMENT)) throw new IllegalStateException("Laskulla ei ole rivejä");
        if (draft.getTotal().signum() < 0) throw new IllegalStateException("Laskun summa ei voi olla negatiivinen. Tee hyvityslasku erikseen.");
        long sequence = invoices.findByTenantId(tenantId).stream().map(Invoice::getNumber).map((v) -> v.replaceAll("\\D", ""))
            .filter((v) -> !v.isBlank()).mapToLong(Long::parseLong).max().orElse(1040L) + 1;
        draft.setNumber("L-" + sequence);
        draft.setReferenceNumber(FinnishMoney.referenceNumber(String.valueOf(sequence)));
        long days = draft.getDueDate() == null ? 14 : Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(draft.getIssueDate(), draft.getDueDate()));
        draft.setIssueDate(LocalDate.now());
        draft.setDueDate(LocalDate.now().plusDays(days));
        draft.setStatus(InvoiceStatus.SENT);
        recalculate(draft);
        Invoice saved = invoices.save(draft);
        webhookEvents.invoiceCreated(saved);
        return saved;
    }

    /** Deletes a draft and returns its job rows to "not invoiced". */
    @Transactional
    public void delete(Long tenantId, Long invoiceId) {
        Invoice draft = draft(tenantId, invoiceId);
        hours.findByInvoiceId(invoiceId).forEach((e) -> e.setInvoice(null));
        materials.findByInvoiceId(invoiceId).forEach((m) -> m.setInvoice(null));
        purchases.findByInvoiceId(invoiceId).forEach((p) -> p.setInvoice(null));
        extras.findByInvoiceId(invoiceId).forEach((w) -> w.setInvoice(null));
        invoices.delete(draft);
    }

    /** Totals from the rows: discounts, comment rows at zero, 25.5 % VAT or none under reverse charge. */
    static void recalculate(Invoice invoice) {
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal labour = BigDecimal.ZERO;
        for (InvoiceLine line : invoice.getLines()) {
            subtotal = subtotal.add(line.getAmount());
            labour = labour.add(line.getWorkShare());
        }
        subtotal = FinnishMoney.money(subtotal);
        labour = FinnishMoney.money(labour);
        boolean reverse = "REVERSE_CHARGE".equals(invoice.getVatMode());
        BigDecimal vat = reverse ? FinnishMoney.money(BigDecimal.ZERO) : FinnishMoney.money(subtotal.multiply(FinnishMoney.VAT_RATE));
        invoice.setSubtotal(subtotal);
        invoice.setLabourNet(labour);
        invoice.setMaterialNet(FinnishMoney.money(subtotal.subtract(labour)));
        invoice.setVat(vat);
        invoice.setTotal(FinnishMoney.money(subtotal.add(vat)));
        boolean household = invoice.getCustomer() != null && invoice.getCustomer().getType() == com.erp.backend.enums.CustomerType.PRIVATE;
        invoice.setHouseholdCredit(household ? FinnishMoney.householdCredit(labour) : FinnishMoney.money(BigDecimal.ZERO));
    }

    private void apply(InvoiceLine line, LineInput input, boolean manual) {
        String kind = input.kind() == null ? (line.getKind() == null ? "MATERIAL" : line.getKind().name()) : input.kind().toUpperCase();
        if (manual) {
            if (!MANUAL_KINDS.contains(kind)) throw new IllegalArgumentException("Rivin laji on työ, tarvike tai kommentti");
            line.setKind(InvoiceLineKind.valueOf(kind));
        }
        String description = input.description() == null ? line.getDescription() : input.description().strip();
        if (description == null || description.isBlank()) throw new IllegalArgumentException("Kirjoita riville teksti");
        line.setDescription(limit(description, 300));
        line.setProductCode(input.productCode() == null ? line.getProductCode() : limit(input.productCode(), 40));
        if (line.getKind() == InvoiceLineKind.COMMENT) {
            line.setQuantity(BigDecimal.ZERO);
            line.setUnit(null);
            line.setUnitPrice(BigDecimal.ZERO);
            line.setDiscountPercent(null);
            line.setAmount(BigDecimal.ZERO.setScale(2));
            line.setWorkShare(BigDecimal.ZERO.setScale(2));
            return;
        }
        BigDecimal quantity = input.quantity() != null ? input.quantity() : line.getQuantity();
        BigDecimal price = input.unitPrice() != null ? input.unitPrice() : line.getUnitPrice();
        if (quantity == null || price == null) throw new IllegalArgumentException("Anna määrä ja à-hinta");
        if (quantity.abs().compareTo(new BigDecimal("1000000")) > 0 || price.abs().compareTo(new BigDecimal("10000000")) > 0) throw new IllegalArgumentException("Tarkista määrä ja hinta");
        BigDecimal discount = input.discountPercent() != null ? input.discountPercent() : line.getDiscountPercent();
        if (discount != null && (discount.signum() < 0 || discount.compareTo(BigDecimal.valueOf(100)) > 0)) throw new IllegalArgumentException("Alennus 0–100 %");
        BigDecimal before = line.getAmount();
        BigDecimal beforeWork = line.getWorkShare();
        line.setQuantity(quantity);
        line.setUnit(input.unit() == null ? line.getUnit() : limit(input.unit(), 10));
        line.setUnitPrice(price);
        line.setDiscountPercent(discount == null || discount.signum() == 0 ? null : discount.setScale(2, RoundingMode.HALF_UP));
        BigDecimal factor = discount == null ? BigDecimal.ONE : BigDecimal.ONE.subtract(discount.movePointLeft(2));
        BigDecimal amount = quantity.multiply(price).multiply(factor).setScale(2, RoundingMode.HALF_UP);
        line.setAmount(amount);
        if (line.getKind() == InvoiceLineKind.LABOUR && manual) {
            line.setWorkShare(amount);
        } else if (line.getKind() == InvoiceLineKind.MATERIAL && manual) {
            line.setWorkShare(BigDecimal.ZERO.setScale(2));
        } else {
            // A job row keeps its share of work in proportion to the new amount.
            BigDecimal share = before == null || before.signum() == 0 || beforeWork == null ? BigDecimal.ZERO
                : beforeWork.multiply(amount).divide(before, 2, RoundingMode.HALF_UP);
            line.setWorkShare(share);
        }
    }

    private static void append(Invoice draft, InvoiceLine line) {
        line.setInvoice(draft);
        line.setPosition(draft.getLines().size() + 1);
        draft.getLines().add(line);
    }

    private static void renumber(Invoice draft) {
        List<InvoiceLine> lines = draft.getLines();
        lines.sort(Comparator.comparingInt(InvoiceLine::getPosition));
        for (int i = 0; i < lines.size(); i++) lines.get(i).setPosition(i + 1);
    }

    private Invoice draft(Long tenantId, Long invoiceId) {
        Invoice invoice = invoiceService.findById(tenantId, invoiceId);
        if (invoice.getStatus() != InvoiceStatus.DRAFT) throw new IllegalStateException("Lasku on jo valmis eikä sitä voi muokata");
        return invoice;
    }

    private static InvoiceLine line(Invoice draft, Long lineId) {
        return draft.getLines().stream().filter((l) -> l.getId().equals(lineId)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Riviä ei löydy"));
    }

    private Customer customer(Long tenantId, Long customerId) {
        return customers.findByIdAndTenantId(customerId, tenantId).orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
    }

    private static String draftNumber() {
        StringBuilder s = new StringBuilder("LUONNOS-");
        for (int i = 0; i < 8; i++) s.append((char) ('A' + RANDOM.nextInt(26)));
        return s.toString();
    }

    private static String limit(String value, int max) {
        String v = value.strip();
        return v.isEmpty() ? null : v.length() > max ? v.substring(0, max) : v;
    }
}
