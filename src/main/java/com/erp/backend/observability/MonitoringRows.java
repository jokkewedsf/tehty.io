package com.erp.backend.observability;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Tables for monitoring; written with JDBC, mapped here so the test database (built from entities) has them. */
public final class MonitoringRows {

    private MonitoringRows() {
    }

    @Entity
    @Table(name = "tenant_usage_daily", uniqueConstraints = @UniqueConstraint(name = "uk_tenant_usage_day", columnNames = {"tenant_id", "usage_date"}))
    public static class UsageDay {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        Long id;
        @Column(name = "tenant_id", nullable = false)
        Long tenantId;
        @Column(name = "usage_date", nullable = false)
        LocalDate usageDate;
        @Column(nullable = false)
        int requests;
        @Column(name = "api_requests", nullable = false)
        int apiRequests;
        @Column(nullable = false)
        int errors;
        @Column(name = "slow_requests", nullable = false)
        int slowRequests;
        @Column(name = "total_millis", nullable = false)
        long totalMillis;
    }

    @Entity
    @Table(name = "error_events")
    public static class ErrorEvent {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        Long id;
        @Column(name = "tenant_id")
        Long tenantId;
        @Column(nullable = false, length = 64)
        String fingerprint;
        @Column(nullable = false, length = 200)
        String exception;
        @Column(length = 1000)
        String message;
        @Column(length = 300)
        String location;
        @Column(length = 10)
        String method;
        @Column(length = 300)
        String path;
        @Column(name = "request_id", length = 40)
        String requestId;
        @Column(nullable = false)
        int occurrences = 1;
        @Column(name = "first_seen", nullable = false)
        Instant firstSeen;
        @Column(name = "last_seen", nullable = false)
        Instant lastSeen;
        @Column(nullable = false)
        boolean resolved;
    }
}
