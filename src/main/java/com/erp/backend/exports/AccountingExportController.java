package com.erp.backend.exports;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CompanyId;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.PurchaseInvoiceRepository;

/**
 * Kirjanpitoaineisto: the period's sales and purchase invoices as one CSV for the bookkeeper (as Finago
 * Ecom hands material to the accountant). A GET, so a read-only user (Kirjanpitäjä) can fetch it.
 * Drafts are left out; amounts in euros with a decimal comma, semicolon separated, UTF-8 with BOM so
 * Excel opens it as it is.
 */
@RestController
@PreAuthorize("hasRole('OFFICE')")
public class AccountingExportController {

    private static final DateTimeFormatter FI = DateTimeFormatter.ofPattern("d.M.yyyy");

    private final InvoiceRepository invoices;
    private final PurchaseInvoiceRepository purchases;

    public AccountingExportController(InvoiceRepository invoices, PurchaseInvoiceRepository purchases) {
        this.invoices = invoices;
        this.purchases = purchases;
    }

    record Row(String kind, LocalDate date, String number, String party, String businessId, LocalDate dueDate,
               BigDecimal net, BigDecimal vat, BigDecimal total, String status, LocalDate paidOn, String reference, String job, String codes) {
    }

    /** A purchase invoice's job: the job its (first) allocation is booked to. */
    private static String[] purchaseJob(com.erp.backend.entities.PurchaseInvoice p) {
        return jobOf(p.getAllocations().stream().map(com.erp.backend.entities.PurchaseAllocation::getProject)
            .filter(java.util.Objects::nonNull).findFirst().orElse(null));
    }

    /** The job's number and its tracking codes ("Kustannuspaikka 120, Hanke H-7"), for the bookkeeper's dimensions. */
    private static String[] jobOf(com.erp.backend.entities.Project p) {
        if (p == null) return new String[] {"", ""};
        String codes = String.join(", ", com.erp.backend.jobs.ProjectDetails.codes(p).stream().map((c) -> c.name() + " " + c.value()).toList());
        return new String[] {p.getCode(), codes};
    }

    @GetMapping("/api/exports/accounting.csv")
    public ResponseEntity<byte[]> accounting(@CompanyId Long tenantId,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from) || from.plusDays(400).isBefore(to)) throw new IllegalArgumentException("Valitse jakso, enintään vuosi.");
        List<Row> rows = new ArrayList<>();
        for (var i : invoices.findByTenantId(tenantId)) {
            if (i.getStatus() == InvoiceStatus.DRAFT || i.getIssueDate() == null || i.getIssueDate().isBefore(from) || i.getIssueDate().isAfter(to)) continue;
            rows.add(new Row("MYYNTI", i.getIssueDate(), i.getNumber(), i.getCustomer() == null ? "" : i.getCustomer().getName(),
                i.getCustomer() == null ? null : i.getCustomer().getBusinessId(), i.getDueDate(), i.getSubtotal(), i.getVat(), i.getTotal(),
                i.getStatus().name(), i.getPaidOn(), i.getReferenceNumber(), jobOf(i.getProject())[0], jobOf(i.getProject())[1]));
        }
        for (var p : purchases.findByTenant(tenantId)) {
            if (p.getInvoiceDate() == null || p.getInvoiceDate().isBefore(from) || p.getInvoiceDate().isAfter(to)) continue;
            rows.add(new Row("OSTO", p.getInvoiceDate(), p.getInvoiceNumber(), p.getSupplierName(), p.getSupplierBusinessId(), p.getDueDate(),
                p.getNetAmount(), p.isReverseCharge() ? BigDecimal.ZERO : p.getVatAmount(), p.total(),
                p.getPaymentStatus() == null ? "OPEN" : p.getPaymentStatus(), p.getPaidOn(), p.getPaymentReference(),
                purchaseJob(p)[0], purchaseJob(p)[1]));
        }
        rows.sort(Comparator.comparing(Row::date).thenComparing(Row::kind).thenComparing((r) -> r.number() == null ? "" : r.number()));
        StringBuilder csv = new StringBuilder("﻿");
        csv.append("Laji;Päivä;Numero;Asiakas tai toimittaja;Y-tunnus;Eräpäivä;Veroton;ALV;Yhteensä;Tila;Maksettu;Viite;Työ;Seurantakoodit\r\n");
        for (Row r : rows) {
            csv.append(String.join(";", r.kind(), r.date().format(FI), cell(r.number()), cell(r.party()), cell(r.businessId()),
                r.dueDate() == null ? "" : r.dueDate().format(FI), euro(r.net()), euro(r.vat()), euro(r.total()), r.status(),
                r.paidOn() == null ? "" : r.paidOn().format(FI), cell(r.reference()), cell(r.job()), cell(r.codes()))).append("\r\n");
        }
        String name = "kirjanpitoaineisto-" + from + "-" + to + ".csv";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
            .header("X-Rows", String.valueOf(rows.size()))
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String euro(BigDecimal value) {
        return value == null ? "" : value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Quotes a cell that holds the separator, a quote or a line break; a leading formula sign is neutralised. */
    private static String cell(String value) {
        if (value == null) return "";
        String v = value.replace("\r", " ").replace("\n", " ");
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        return v.contains(";") || v.contains("\"") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }
}
