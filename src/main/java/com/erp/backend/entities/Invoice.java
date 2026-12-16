package com.erp.backend.entities;

import com.erp.backend.enums.InvoiceStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "invoices",
       uniqueConstraints = @UniqueConstraint(name = "uk_invoice_tenant_number", columnNames = {"tenant_id", "number"}))
@Getter
@Setter
@NoArgsConstructor
public class Invoice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String number;

    @Column(nullable = false)
    private String referenceNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvoiceStatus status;

    @Column(nullable = false)
    private LocalDate issueDate;

    @Column(nullable = false)
    private LocalDate dueDate;

    @Column(nullable = false)
    private String paymentTerms;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal labourNet;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal materialNet;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal vat;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal total;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal householdCredit;

    @Column(nullable = false)
    private String sellerName;

    @Column(nullable = false)
    private String sellerBusinessId;

    // The seller's details as they were when the invoice was issued. A later change to the
    // company's settings must not change an invoice that was already sent.
    @Column(length = 400)
    private String sellerAddress;

    @Column(length = 200)
    private String sellerEmail;

    @Column(length = 50)
    private String sellerPhone;

    @Column(length = 34)
    private String sellerIban;

    @Column(length = 11)
    private String sellerBic;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id")
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    /** NORMAL (25.5 % VAT) or REVERSE_CHARGE (construction services, buyer pays the VAT) (V31). */
    @Column(name = "vat_mode", length = 20)
    private String vatMode;

    @Column(name = "buyer_reference", length = 70)
    private String buyerReference;

    @Column(name = "late_interest", precision = 5, scale = 2)
    private BigDecimal lateInterest;

    @Column(name = "extra_text", length = 1000)
    private String extraText;

    /** When the last payment reminder was emailed (V33). */
    @Column(name = "reminded_at")
    private java.time.Instant remindedAt;

    /** Paid so far, from bank statements or marked by hand; null until the first payment. */
    @Column(name = "paid_amount", precision = 12, scale = 2)
    private BigDecimal paidAmount;

    @Column(name = "paid_on")
    private LocalDate paidOn;

    /** When and how the invoice went to the customer (Lähetystapa): EMAIL, EINVOICE or PAPER. */
    @Column(name = "sent_at")
    private java.time.Instant sentAt;

    @Column(name = "sent_via", length = 10)
    private String sentVia;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private java.util.List<InvoiceLine> lines = new java.util.ArrayList<>();
}
