package com.erp.backend.payments;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.User;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.publicapi.WebhookEvents;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.services.AuditService;

/**
 * Bank statement import (Laskut > Tuo tiliote): payments are matched to invoices by reference
 * number. A preview changes nothing; an import records each payment once (by the bank's archive
 * id), adds it to the invoice's paid amount and marks the invoice paid when the total is covered.
 */
@Service
public class BankPayments {

    public enum Outcome { PAID, PARTIAL, OVERPAID, CORRECTION, UNKNOWN, NOT_SENT, DUPLICATE }

    public record Row(String archiveId, String bookingDate, BigDecimal amount, String reference, String payerName,
        Long invoiceId, String invoiceNumber, String customerName, BigDecimal invoiceTotal, BigDecimal paidAfter, Outcome outcome) {
    }

    public record Result(boolean saved, List<Row> rows, int matched, int paid, int unknown, int duplicates, BigDecimal matchedAmount) {
    }

    private final InvoiceRepository invoices;
    private final JdbcTemplate jdbc;
    private final WebhookEvents webhookEvents;
    private final AuditService audit;

    public BankPayments(InvoiceRepository invoices, JdbcTemplate jdbc, WebhookEvents webhookEvents, AuditService audit) {
        this.invoices = invoices;
        this.jdbc = jdbc;
        this.webhookEvents = webhookEvents;
        this.audit = audit;
    }

    @Transactional
    public Result run(User user, byte[] file, String fileName, boolean save) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Maksut kirjaa toimisto.");
        if (file == null || file.length == 0) throw new IllegalArgumentException("Valitse pankin tiliote tai viitesiirtotiedosto.");
        Long tenantId = user.getTenant().getId();
        List<StatementParser.Payment> payments = StatementParser.parse(file);

        Map<String, Invoice> byReference = new HashMap<>();
        for (Invoice invoice : invoices.findByTenantId(tenantId)) {
            String ref = StatementParser.normalise(invoice.getReferenceNumber());
            if (ref != null) byReference.put(ref, invoice);
        }
        Set<String> seen = new HashSet<>(jdbc.queryForList("select archive_id from bank_payments where tenant_id = ?", String.class, tenantId));
        Map<Long, BigDecimal> paidSoFar = new HashMap<>();

        List<Row> rows = new ArrayList<>();
        int matched = 0, paid = 0, unknown = 0, duplicates = 0;
        BigDecimal matchedAmount = BigDecimal.ZERO;
        for (StatementParser.Payment p : payments) {
            if (!seen.add(p.archiveId())) {
                rows.add(row(p, null, null, Outcome.DUPLICATE));
                duplicates++;
                continue;
            }
            Invoice invoice = byReference.get(StatementParser.normalise(p.reference()));
            Outcome outcome;
            BigDecimal after = null;
            if (invoice == null) {
                outcome = Outcome.UNKNOWN;
                unknown++;
            } else if (invoice.getStatus() == InvoiceStatus.DRAFT) {
                outcome = Outcome.NOT_SENT;
                unknown++;
            } else {
                BigDecimal before = paidSoFar.computeIfAbsent(invoice.getId(), (id) -> invoice.getPaidAmount() != null ? invoice.getPaidAmount()
                    : invoice.getStatus() == InvoiceStatus.PAID ? invoice.getTotal() : BigDecimal.ZERO);
                after = before.add(p.amount());
                paidSoFar.put(invoice.getId(), after);
                int cmp = after.compareTo(invoice.getTotal());
                outcome = p.amount().signum() < 0 ? Outcome.CORRECTION : cmp == 0 ? Outcome.PAID : cmp < 0 ? Outcome.PARTIAL : Outcome.OVERPAID;
                matched++;
                matchedAmount = matchedAmount.add(p.amount());
                if (outcome == Outcome.PAID || outcome == Outcome.OVERPAID) paid++;
                if (save) apply(invoice, p, after);
            }
            rows.add(row(p, invoice, after, outcome));
            if (save) {
                jdbc.update("insert into bank_payments (tenant_id, archive_id, booking_date, amount, reference, payer_name, source_file, invoice_id, outcome, created_at, created_by) "
                    + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", tenantId, p.archiveId(), p.bookingDate(), p.amount(), p.reference(), p.payerName(),
                    fileName, invoice == null || outcome == Outcome.NOT_SENT ? null : invoice.getId(), outcome.name(), Timestamp.from(Instant.now()), user.getEmail());
            }
        }
        if (save) audit.record("payments.imported", "BankStatement", null, (fileName == null ? "tiliote" : fileName) + ": " + matched + " kohdistettu, "
            + paid + " maksettu, " + unknown + " kohdistamatta, " + duplicates + " jo tuotu");
        return new Result(save, rows, matched, paid, unknown, duplicates, matchedAmount);
    }

    private void apply(Invoice invoice, StatementParser.Payment p, BigDecimal after) {
        boolean wasPaid = invoice.getStatus() == InvoiceStatus.PAID;
        invoice.setPaidAmount(after);
        if (after.compareTo(invoice.getTotal()) >= 0) {
            invoice.setStatus(InvoiceStatus.PAID);
            if (invoice.getPaidOn() == null || !wasPaid) invoice.setPaidOn(p.bookingDate());
            if (!wasPaid) webhookEvents.invoicePaid(invoice);
        } else if (wasPaid) {
            // A correction took the invoice below its total: it is open again.
            invoice.setStatus(InvoiceStatus.SENT);
            invoice.setPaidOn(null);
        }
        invoices.save(invoice);
    }

    /** Payments that matched no invoice, newest first, for the office to sort out by hand. */
    public List<Map<String, Object>> unmatched(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Maksut kirjaa toimisto.");
        return jdbc.queryForList("select id, booking_date, amount, reference, payer_name, source_file, outcome from bank_payments "
            + "where tenant_id = ? and invoice_id is null order by booking_date desc, id desc limit 200", user.getTenant().getId())
            .stream().map((row) -> {
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                row.forEach((key, value) -> out.put(key.toLowerCase(java.util.Locale.ROOT), value instanceof java.sql.Date d ? d.toLocalDate().toString() : value));
                return out;
            }).toList();
    }

    private static Row row(StatementParser.Payment p, Invoice invoice, BigDecimal after, Outcome outcome) {
        return new Row(p.archiveId(), p.bookingDate().toString(), p.amount(), p.reference(), p.payerName(),
            invoice == null ? null : invoice.getId(), invoice == null ? null : invoice.getNumber(),
            invoice == null || invoice.getCustomer() == null ? null : invoice.getCustomer().getName(),
            invoice == null ? null : invoice.getTotal(), after, outcome);
    }
}
