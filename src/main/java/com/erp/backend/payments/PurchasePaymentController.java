package com.erp.backend.payments;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.User;

/** Ostolaskujen maksu: approve, reopen, and the SEPA payment file for the bank (office only). */
@RestController
@PreAuthorize("hasRole('OFFICE')")
public class PurchasePaymentController {

    public record FileRequest(List<Long> invoiceIds, LocalDate paymentDate) {
    }

    private final PurchasePayments payments;

    public PurchasePaymentController(PurchasePayments payments) {
        this.payments = payments;
    }

    @PostMapping("/api/purchase-invoices/{id}/approve")
    public ResponseEntity<Void> approve(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @PathVariable Long id) {
        payments.approve(user, tenantId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/purchase-invoices/{id}/reopen")
    public ResponseEntity<Void> reopen(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @PathVariable Long id) {
        payments.reopen(user, tenantId, id);
        return ResponseEntity.noContent().build();
    }

    /** The file is downloaded and uploaded to the bank's web service; the invoices are marked paid on the date. */
    @PostMapping("/api/purchase-invoices/payment-file")
    public ResponseEntity<byte[]> paymentFile(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @RequestBody FileRequest request) {
        var file = payments.paymentFile(user, tenantId, request == null ? null : request.invoiceIds(), request == null ? null : request.paymentDate());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName() + "\"")
            .header("X-Payment-Count", String.valueOf(file.count()))
            .header("X-Payment-Total", file.total().toPlainString())
            .contentType(new MediaType("application", "xml", StandardCharsets.UTF_8))
            .body(file.xml().getBytes(StandardCharsets.UTF_8));
    }
}
