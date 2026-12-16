package com.erp.backend.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A supplier's invoice to the company (ostolasku). Its net amount is split over projects
 * and budget lines with {@link PurchaseAllocation}s, which then count as project costs.
 */
@Entity
@Table(name = "purchase_invoices",
       uniqueConstraints = @UniqueConstraint(name = "uk_purchase_invoice_supplier_number",
           columnNames = {"tenant_id", "supplier_key", "invoice_number"}))
@Getter
@Setter
@NoArgsConstructor
public class PurchaseInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(nullable = false, length = 200)
    private String supplierName;

    @Column(length = 20)
    private String supplierBusinessId;

    /** The supplier's business ID, or its lower-cased name without one: what duplicates are checked by. */
    @Column(name = "supplier_key", nullable = false, length = 200)
    private String supplierKey;

    /** The supplier's own invoice number. */
    @Column(name = "invoice_number", nullable = false, length = 50)
    private String invoiceNumber;

    @Column(nullable = false)
    private LocalDate invoiceDate;

    private LocalDate dueDate;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal netAmount;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal vatAmount;

    /** Construction services under the reverse charge: the invoice carries no VAT. */
    @Column(nullable = false)
    private boolean reverseCharge;

    @Column(length = 500)
    private String description;

    @OneToMany(mappedBy = "purchaseInvoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<PurchaseAllocation> allocations = new ArrayList<>();

    /** Payment (Ostolaskujen maksu): where the money goes, approval, and when it went to the bank. */
    @Column(name = "supplier_iban", length = 34)
    private String supplierIban;

    @Column(name = "supplier_bic", length = 11)
    private String supplierBic;

    @Column(name = "payment_reference", length = 35)
    private String paymentReference;

    /** OPEN, APPROVED (waiting for the payment file) or PAID. */
    @Column(name = "payment_status", nullable = false, length = 12)
    private String paymentStatus = "OPEN";

    @Column(name = "approved_by_name", length = 120)
    private String approvedByName;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "paid_on")
    private LocalDate paidOn;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    public BigDecimal total() {
        return netAmount.add(vatAmount);
    }

    public BigDecimal allocatedAmount() {
        return allocations.stream().map(PurchaseAllocation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
