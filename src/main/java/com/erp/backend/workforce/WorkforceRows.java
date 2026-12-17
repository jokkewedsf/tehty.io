package com.erp.backend.workforce;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Absences, expense claims, pay details and expense rates (V29). */
public final class WorkforceRows {

    private WorkforceRows() {
    }

    @Entity(name = "Absence")
    @Table(name = "absences")
    @Getter
    @Setter
    public static class Absence {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false)
        private Long userId;
        @Column(nullable = false, length = 20)
        private String kind;
        @Column(name = "start_date", nullable = false)
        private LocalDate startDate;
        @Column(name = "end_date", nullable = false)
        private LocalDate endDate;
        @Column(name = "hours_per_day", precision = 5, scale = 2)
        private BigDecimal hoursPerDay;
        @Column(length = 500)
        private String note;
        /** PENDING, APPROVED or REJECTED. */
        @Column(nullable = false, length = 10)
        private String status = "PENDING";
        @Column(name = "created_by_name", length = 160)
        private String createdByName;
        @Column(name = "decided_by_name", length = 160)
        private String decidedByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    @Entity(name = "ExpenseClaim")
    @Table(name = "expense_claims")
    @Getter
    @Setter
    public static class Expense {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false)
        private Long userId;
        @Column(name = "project_id")
        private Long projectId;
        @Column(name = "claim_date", nullable = false)
        private LocalDate claimDate;
        @Column(nullable = false, length = 20)
        private String kind;
        @Column(nullable = false, precision = 10, scale = 2)
        private BigDecimal quantity;
        @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
        private BigDecimal unitPrice;
        @Column(nullable = false, precision = 12, scale = 2)
        private BigDecimal amount;
        @Column(length = 500)
        private String description;
        @Column(length = 300)
        private String route;
        @Column(nullable = false, length = 10)
        private String status = "PENDING";
        @Column(name = "created_by_name", length = 160)
        private String createdByName;
        @Column(name = "decided_by_name", length = 160)
        private String decidedByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    @Entity(name = "EmployeePay")
    @Table(name = "employee_pay")
    @Getter
    @Setter
    public static class Pay {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false, unique = true)
        private Long userId;
        @Column(name = "employee_number", length = 40)
        private String employeeNumber;
        /** Veronumero: 12 digits, on the worker's Valtti card; needed for the construction site report. */
        @Column(name = "tax_number", length = 12)
        private String taxNumber;
        /** Työsuhteen alkupäivä, for the holiday rate. */
        @Column(name = "employment_start")
        private LocalDate employmentStart;
        @Column(name = "hourly_wage", precision = 10, scale = 2)
        private BigDecimal hourlyWage;
        @Column(name = "hourly_cost", precision = 10, scale = 2)
        private BigDecimal hourlyCost;
        @Column(name = "daily_hours", nullable = false, precision = 4, scale = 2)
        private BigDecimal dailyHours = new BigDecimal("7.50");
        @Column(name = "wage_group", length = 60)
        private String wageGroup;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }

    @Entity(name = "ExpenseRates")
    @Table(name = "expense_rates")
    @Getter
    @Setter
    public static class Rates {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false, unique = true)
        private Long tenantId;
        @Column(name = "km_rate", nullable = false, precision = 6, scale = 3)
        private BigDecimal kmRate;
        @Column(name = "daily_full", nullable = false, precision = 8, scale = 2)
        private BigDecimal dailyFull;
        @Column(name = "daily_partial", nullable = false, precision = 8, scale = 2)
        private BigDecimal dailyPartial;
        @Column(nullable = false, precision = 8, scale = 2)
        private BigDecimal meal;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }
}
