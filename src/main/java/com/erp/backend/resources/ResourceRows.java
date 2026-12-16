package com.erp.backend.resources;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** resources and resource_bookings; written with JDBC, mapped so the test database has the tables. */
public final class ResourceRows {

    private ResourceRows() {
    }

    @Entity
    @Table(name = "resources")
    public static class ResourceRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(nullable = false, length = 120) String name;
        @Column(nullable = false, length = 12) String kind;
        @Column(length = 40) String identifier;
        @Column(length = 1000) String notes;
        @Column(nullable = false) boolean active = true;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }

    @Entity
    @Table(name = "resource_bookings")
    public static class BookingRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(name = "resource_id", nullable = false) Long resourceId;
        @Column(name = "project_id", nullable = false) Long projectId;
        @Column(name = "start_date", nullable = false) LocalDate startDate;
        @Column(name = "end_date", nullable = false) LocalDate endDate;
        @Column(length = 300) String note;
        @Column(name = "created_by_name", length = 120) String createdByName;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }
}
