package com.erp.backend.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** Part of a purchase invoice's net amount booked to a project, and optionally to one of its budget lines. */
@Entity
@Table(name = "purchase_allocations")
@Getter
@Setter
@NoArgsConstructor
public class PurchaseAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_invoice_id", nullable = false)
    private PurchaseInvoice purchaseInvoice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "budget_line_id")
    private ProjectBudgetLine budgetLine;

    /** Without VAT. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(length = 200)
    private String description;

    /** Billed on to the customer on the job's next invoice. */
    @Column(nullable = false)
    private boolean billable;

    /** Markup added when billed on, e.g. 10 for +10 %. */
    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal markupPercent = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;

    /** Billed outside Kenttä ("Merkitse laskutetuksi"): never put on an invoice here. */
    @Column(name = "billed_outside", nullable = false)
    private boolean billedOutside;
}
