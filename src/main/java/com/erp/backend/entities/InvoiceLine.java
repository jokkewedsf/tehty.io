package com.erp.backend.entities;

import com.erp.backend.enums.InvoiceLineKind;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One row on a sales invoice. Amounts are without VAT. */
@Entity
@Table(name = "invoice_lines")
@Getter
@Setter
@NoArgsConstructor
public class InvoiceLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvoiceLineKind kind;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal quantity;

    @Column(length = 10)
    private String unit;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal unitPrice;

    /** quantity × unit price, rounded to cents. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    /** The part of the amount that is work, for the household tax credit. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal workShare;

    /** The seller's product code, shown on the invoice when set (V31). */
    @Column(name = "product_code", length = 40)
    private String productCode;

    /** Discount from quantity × unit price, in percent. */
    @Column(name = "discount_percent", precision = 5, scale = 2)
    private BigDecimal discountPercent;

    /** Typed in the invoice editor, not taken from a job; only these can be removed one by one. */
    @Column(nullable = false)
    private boolean manual;

    public static InvoiceLine of(InvoiceLineKind kind, String description, BigDecimal quantity, String unit,
                                 BigDecimal unitPrice, BigDecimal workShare) {
        InvoiceLine line = new InvoiceLine();
        line.setKind(kind);
        line.setDescription(description.length() > 300 ? description.substring(0, 300) : description);
        line.setQuantity(quantity);
        line.setUnit(unit);
        line.setUnitPrice(unitPrice);
        line.setAmount(quantity.multiply(unitPrice).setScale(2, java.math.RoundingMode.HALF_UP));
        line.setWorkShare(workShare.setScale(2, java.math.RoundingMode.HALF_UP));
        return line;
    }
}
