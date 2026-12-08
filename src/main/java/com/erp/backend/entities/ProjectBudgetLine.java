package com.erp.backend.entities;

import com.erp.backend.enums.CostType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One line of a project's cost budget, usually one Talo80 code (e.g. "1100 Maatyöt").
 * Hours and materials booked to the line are its actual costs.
 */
@Entity
@Table(name = "project_budget_lines")
@Getter
@Setter
@NoArgsConstructor
public class ProjectBudgetLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    /** Talo80 code or the company's own cost code. */
    @Column(nullable = false, length = 20)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CostType costType;

    /** Budgeted cost, without VAT. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal budgetAmount;

    /** Budgeted hours, for labour lines. */
    @Column(precision = 19, scale = 2)
    private BigDecimal budgetHours;

    @Column(nullable = false)
    private LocalDateTime createdAt;
}
