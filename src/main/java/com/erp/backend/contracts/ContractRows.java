package com.erp.backend.contracts;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** sites and service_contracts; written with JDBC, mapped so the test database has the tables. */
public final class ContractRows {

    private ContractRows() {
    }

    @Entity
    @Table(name = "sites")
    public static class SiteRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(name = "customer_id", nullable = false) Long customerId;
        @Column(nullable = false, length = 120) String name;
        @Column(length = 200) String address;
        @Column(name = "postal_code", length = 10) String postalCode;
        @Column(length = 80) String city;
        @Column(name = "access_info", length = 500) String accessInfo;
        @Column(length = 2000) String notes;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }

    @Entity
    @Table(name = "service_contracts")
    public static class ContractRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(name = "customer_id", nullable = false) Long customerId;
        @Column(name = "site_id") Long siteId;
        @Column(nullable = false, length = 120) String name;
        @Column(length = 2000) String description;
        @Column(name = "visit_interval_months") Integer visitIntervalMonths;
        @Column(name = "next_visit_date") LocalDate nextVisitDate;
        @Column(name = "visit_budget", precision = 12, scale = 2) BigDecimal visitBudget;
        @Column(name = "fee_amount", precision = 12, scale = 2) BigDecimal feeAmount;
        @Column(name = "fee_interval_months") Integer feeIntervalMonths;
        @Column(name = "next_fee_date") LocalDate nextFeeDate;
        @Column(name = "fee_text", length = 200) String feeText;
        @Column(name = "lead_days", nullable = false) int leadDays = 14;
        @Column(nullable = false) boolean active = true;
        @Column(name = "last_visit_project_id") Long lastVisitProjectId;
        @Column(name = "last_fee_invoice_id") Long lastFeeInvoiceId;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }
}
