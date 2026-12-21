package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Invoice;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.services.InvoiceService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/invoices")
@PreAuthorize("hasRole('OFFICE')")
public class InvoiceController {

    private final InvoiceService invoiceService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.services.InvoiceDrafts drafts;

    public InvoiceController(InvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    @GetMapping
    public ResponseEntity<List<InvoiceSummary>> list(@CompanyId Long tenantId) {
        return ResponseEntity.ok(invoiceService.findByTenant(tenantId).stream().map(InvoiceSummary::from).toList());
    }

    @GetMapping("/{invoiceId}")
    public ResponseEntity<InvoiceSummary> get(@CompanyId Long tenantId, @PathVariable Long invoiceId) {
        return ResponseEntity.ok(InvoiceSummary.from(invoiceService.findById(tenantId, invoiceId)));
    }

    @PutMapping("/{invoiceId}")
    public ResponseEntity<InvoiceSummary> update(@CompanyId Long tenantId,
                                                 @PathVariable Long invoiceId,
                                                 @RequestBody UpdateInvoiceRequest request) {
        return ResponseEntity.ok(InvoiceSummary.from(invoiceService.update(tenantId, invoiceId, request.status(), request.dueDate(), request.paymentTerms())));
    }

    @PostMapping("/{invoiceId}/mark-paid")
    public ResponseEntity<InvoiceSummary> markPaid(@CompanyId Long tenantId, @PathVariable Long invoiceId) {
        return ResponseEntity.ok(InvoiceSummary.from(invoiceService.markPaid(tenantId, invoiceId)));
    }

    // ---- the invoice editor: drafts ----

    public record NewDraftRequest(Long customerId, Long projectId) {
    }

    @PostMapping("/drafts")
    public ResponseEntity<InvoiceSummary> createDraft(@CompanyId Long tenantId, @RequestBody NewDraftRequest request) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.create(tenantId, request.customerId(), request.projectId())));
    }

    @PutMapping("/{invoiceId}/draft")
    public ResponseEntity<InvoiceSummary> updateDraft(@CompanyId Long tenantId, @PathVariable Long invoiceId,
                                                      @RequestBody com.erp.backend.services.InvoiceDrafts.DraftInput input) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.updateDraft(tenantId, invoiceId, input)));
    }

    @PostMapping("/{invoiceId}/jobs/{projectId}")
    public ResponseEntity<InvoiceSummary> addJob(@CompanyId Long tenantId, @PathVariable Long invoiceId, @PathVariable Long projectId) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.addJob(tenantId, invoiceId, projectId)));
    }

    @PostMapping("/{invoiceId}/lines")
    public ResponseEntity<InvoiceSummary> addLine(@CompanyId Long tenantId, @PathVariable Long invoiceId,
                                                  @RequestBody com.erp.backend.services.InvoiceDrafts.LineInput input) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.addLine(tenantId, invoiceId, input)));
    }

    @PutMapping("/{invoiceId}/lines/{lineId}")
    public ResponseEntity<InvoiceSummary> updateLine(@CompanyId Long tenantId, @PathVariable Long invoiceId, @PathVariable Long lineId,
                                                     @RequestBody com.erp.backend.services.InvoiceDrafts.LineInput input) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.updateLine(tenantId, invoiceId, lineId, input)));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/{invoiceId}/lines/{lineId}")
    public ResponseEntity<InvoiceSummary> deleteLine(@CompanyId Long tenantId, @PathVariable Long invoiceId, @PathVariable Long lineId) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.deleteLine(tenantId, invoiceId, lineId)));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.services.InvoiceReminders reminders;

    @PostMapping("/{invoiceId}/reminder")
    public ResponseEntity<InvoiceSummary> reminder(@org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                   @PathVariable Long invoiceId) {
        return ResponseEntity.ok(InvoiceSummary.from(reminders.send(user, invoiceId)));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.services.InvoiceSending sending;

    public record SendRequest(String to, String via) {
    }

    /** Lähetä sähköpostilla: the customer's language, with the payment details and virtual barcode. */
    @PostMapping("/{invoiceId}/send-email")
    public ResponseEntity<InvoiceSummary> sendEmail(@org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                    @PathVariable Long invoiceId, @RequestBody(required = false) SendRequest request) {
        return ResponseEntity.ok(InvoiceSummary.from(sending.sendEmail(user, invoiceId, request == null ? null : request.to())));
    }

    /** Merkitse lähetetyksi: sent as an e-invoice through the operator, or by post. */
    @PostMapping("/{invoiceId}/mark-sent")
    public ResponseEntity<InvoiceSummary> markSent(@org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                   @PathVariable Long invoiceId, @RequestBody SendRequest request) {
        return ResponseEntity.ok(InvoiceSummary.from(sending.markSent(user, invoiceId, request == null ? null : request.via())));
    }

    @PostMapping("/{invoiceId}/finish")
    public ResponseEntity<InvoiceSummary> finish(@CompanyId Long tenantId, @PathVariable Long invoiceId) {
        return ResponseEntity.ok(InvoiceSummary.from(drafts.finish(tenantId, invoiceId)));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/{invoiceId}")
    public ResponseEntity<Void> deleteDraft(@CompanyId Long tenantId, @PathVariable Long invoiceId) {
        drafts.delete(tenantId, invoiceId);
        return ResponseEntity.noContent().build();
    }

    public record UpdateInvoiceRequest(String status, LocalDate dueDate, String paymentTerms) {
    }

    public record LineRow(Long id, String kind, String productCode, String description, BigDecimal quantity, String unit, BigDecimal unitPrice,
                          BigDecimal discountPercent, BigDecimal amount, BigDecimal workShare) {
        static LineRow from(com.erp.backend.entities.InvoiceLine line) {
            return new LineRow(line.getId(), line.getKind().name(), line.getProductCode(), line.getDescription(), line.getQuantity(), line.getUnit(),
                line.getUnitPrice(), line.getDiscountPercent(), line.getAmount(), line.getWorkShare());
        }
    }

    public record InvoiceSummary(Long id, String number, String reference, String status, LocalDate issueDate,
                                 LocalDate dueDate, String paymentTerms, Long customerId, String customerName,
                                 String customerType, Long projectId, String projectName, BigDecimal labourNet,
                                 BigDecimal materialNet, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
                                 BigDecimal householdCredit, String sellerName, String sellerBusinessId,
                                 String sellerAddress, String sellerEmail, String sellerPhone, String sellerIban,
                                 String sellerBic, List<LineRow> lines, String vatMode, String buyerReference, BigDecimal lateInterest,
                                 String extraText, java.time.Instant remindedAt, BigDecimal paidAmount, LocalDate paidOn,
                                 String language, String delivery, String customerEmail, String einvoiceAddress, String einvoiceOperator,
                                 java.time.Instant sentAt, String sentVia, boolean unitPricesWithVat) {
        public static InvoiceSummary from(Invoice invoice) {
            String status = displayedStatus(invoice);
            return new InvoiceSummary(invoice.getId(), invoice.getNumber(), invoice.getReferenceNumber(), status,
                invoice.getIssueDate(), invoice.getDueDate(), invoice.getPaymentTerms(),
                invoice.getCustomer() == null ? null : invoice.getCustomer().getId(),
                invoice.getCustomer() == null ? "" : invoice.getCustomer().getName(),
                invoice.getCustomer() == null || invoice.getCustomer().getType() == null ? null : invoice.getCustomer().getType().name(),
                invoice.getProject() == null ? null : invoice.getProject().getId(),
                invoice.getProject() == null ? "" : invoice.getProject().getName(),
                invoice.getLabourNet(), invoice.getMaterialNet(), invoice.getSubtotal(), invoice.getVat(),
                invoice.getTotal(), invoice.getHouseholdCredit(), invoice.getSellerName(), invoice.getSellerBusinessId(),
                invoice.getSellerAddress(), invoice.getSellerEmail(), invoice.getSellerPhone(),
                com.erp.backend.services.FinnishIban.format(invoice.getSellerIban()), invoice.getSellerBic(),
                invoice.getLines().stream().sorted(java.util.Comparator.comparingInt(com.erp.backend.entities.InvoiceLine::getPosition)).map(LineRow::from).toList(),
                invoice.getVatMode() == null ? "NORMAL" : invoice.getVatMode(), invoice.getBuyerReference(), invoice.getLateInterest(), invoice.getExtraText(),
                invoice.getRemindedAt(), invoice.getPaidAmount(), invoice.getPaidOn(),
                com.erp.backend.services.InvoiceSending.languageOf(invoice), com.erp.backend.services.InvoiceSending.deliveryOf(invoice),
                com.erp.backend.services.InvoiceSending.invoiceEmailOf(invoice.getCustomer()),
                invoice.getCustomer() == null ? null : invoice.getCustomer().getEinvoiceAddress(),
                invoice.getCustomer() == null ? null : invoice.getCustomer().getEinvoiceOperator(),
                invoice.getSentAt(), invoice.getSentVia(),
                invoice.getCustomer() != null && Boolean.TRUE.equals(invoice.getCustomer().getUnitPricesWithVat()));
        }

        private static String displayedStatus(Invoice invoice) {
            if (invoice.getStatus() == InvoiceStatus.SENT && invoice.getDueDate() != null && invoice.getDueDate().isBefore(LocalDate.now())) {
                return InvoiceStatus.OVERDUE.name();
            }
            return invoice.getStatus() == null ? null : invoice.getStatus().name();
        }
    }
}
