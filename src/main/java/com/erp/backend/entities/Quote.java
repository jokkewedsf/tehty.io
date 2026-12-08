package com.erp.backend.entities;

import com.erp.backend.enums.QuoteStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "quotes",
       uniqueConstraints = @UniqueConstraint(name = "uk_quote_tenant_number", columnNames = {"tenant_id", "quote_number"}))
@NoArgsConstructor
@Getter
@Setter
public class Quote {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String quoteNumber;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal vat;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal targetMargin;

    @Column(precision = 5, scale = 2)
    private BigDecimal marginPercent;

    @Column(precision = 19, scale = 4)
    private BigDecimal labourAmount;

    @Column(precision = 19, scale = 4)
    private BigDecimal materialAmount;

    private Long convertedProjectId;

    @Column(length = 64, unique = true)
    private String shareToken;

    @Column(length = 120)
    private String responseName;

    @Column(length = 1000)
    private String responseComment;

    private LocalDateTime respondedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private QuoteStatus status;

    @Column(nullable = false)
    private LocalDate validityDate;

    @Column(length = 500)
    private String paymentTerms;

    @Column(length = 500)
    private String deliveryTerms;

    @Column(length = 1000)
    private String internalNotes;

    @Column(length = 1000)
    private String customerNotes;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
