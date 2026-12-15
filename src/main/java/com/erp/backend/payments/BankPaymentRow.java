package com.erp.backend.payments;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** A payment from a bank statement file; written with JDBC, mapped so the test database has the table. */
@Entity
@Table(name = "bank_payments", uniqueConstraints = @UniqueConstraint(name = "uk_bank_payment_archive", columnNames = {"tenant_id", "archive_id"}))
public class BankPaymentRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "tenant_id", nullable = false)
    Long tenantId;
    @Column(name = "archive_id", nullable = false, length = 60)
    String archiveId;
    @Column(name = "booking_date", nullable = false)
    LocalDate bookingDate;
    @Column(nullable = false, precision = 12, scale = 2)
    BigDecimal amount;
    @Column(length = 40)
    String reference;
    @Column(name = "payer_name", length = 140)
    String payerName;
    @Column(name = "source_file", length = 200)
    String sourceFile;
    @Column(name = "invoice_id")
    Long invoiceId;
    @Column(nullable = false, length = 20)
    String outcome;
    @Column(name = "created_at", nullable = false)
    Instant createdAt;
    @Column(name = "created_by", length = 200)
    String createdBy;
}
