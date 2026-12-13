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

    public record UpdateInvoiceRequest(String status, LocalDate dueDate, String paymentTerms) {
    }

    public record LineRow(String kind, String description, BigDecimal quantity, String unit, BigDecimal unitPrice,
                          BigDecimal amount, BigDecimal workShare) {
        static LineRow from(com.erp.backend.entities.InvoiceLine line) {
            return new LineRow(line.getKind().name(), line.getDescription(), line.getQuantity(), line.getUnit(),
                line.getUnitPrice(), line.getAmount(), line.getWorkShare());
        }
    }

    public record InvoiceSummary(Long id, String number, String reference, String status, LocalDate issueDate,
                                 LocalDate dueDate, String paymentTerms, Long customerId, String customerName,
                                 String customerType, Long projectId, String projectName, BigDecimal labourNet,
                                 BigDecimal materialNet, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
                                 BigDecimal householdCredit, String sellerName, String sellerBusinessId,
                                 String sellerAddress, String sellerEmail, String sellerPhone, String sellerIban,
                                 String sellerBic, List<LineRow> lines) {
        static InvoiceSummary from(Invoice invoice) {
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
                invoice.getLines().stream().map(LineRow::from).toList());
        }

        private static String displayedStatus(Invoice invoice) {
            if (invoice.getStatus() == InvoiceStatus.SENT && invoice.getDueDate() != null && invoice.getDueDate().isBefore(LocalDate.now())) {
                return InvoiceStatus.OVERDUE.name();
            }
            return invoice.getStatus() == null ? null : invoice.getStatus().name();
        }
    }
}
