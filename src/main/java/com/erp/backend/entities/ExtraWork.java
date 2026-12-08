package com.erp.backend.entities;

import com.erp.backend.enums.ExtraWorkStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Extra or changed work (lisätyö) agreed with the customer during a job. The customer approves
 * it, by link or as recorded by an admin, before it is billed.
 */
@Entity
@Table(name = "extra_works")
@Getter
@Setter
@NoArgsConstructor
public class ExtraWork {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 1000)
    private String description;

    /** Price without VAT; null until the office prices it. */
    @Column(precision = 19, scale = 2)
    private BigDecimal amount;

    /** Share of the price that is work, for the household tax credit. */
    @Column(nullable = false)
    private int workSharePercent = 100;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ExtraWorkStatus status = ExtraWorkStatus.PENDING;

    /** Link token for the customer's approval page. */
    @Column(length = 64, unique = true)
    private String approvalToken;

    @Column(length = 200)
    private String decisionName;

    private LocalDateTime decidedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    private User createdBy;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;
}
