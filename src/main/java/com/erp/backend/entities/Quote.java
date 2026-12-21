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

    /** Who in the company follows this quote up. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;

    /** When to contact the customer next. */
    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    /** Where the request came from, e.g. Puhelin, Verkkosivut, Urakkamaailma. */
    @Column(length = 60)
    private String source;

    /** What the customer asked for, in their words. */
    @Column(name = "request_description", length = 4000)
    private String requestDescription;

    /** Why the quote was lost (required when marking it lost). */
    @Column(name = "lost_reason", length = 300)
    private String lostReason;

    /** When it was won or lost. */
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    /** When the quote was first shared with the customer, and the follow-ups sent since (V54). */
    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "follow_ups_sent", nullable = false)
    private int followUpsSent;

    @Column(name = "last_follow_up_at")
    private LocalDateTime lastFollowUpAt;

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
