package com.erp.backend.stock;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Stock tables; written with JDBC, mapped so the test database has them. */
public final class StockRows {

    private StockRows() {
    }

    @Entity
    @Table(name = "stock_locations")
    public static class LocationRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(nullable = false, length = 80) String name;
        @Column(nullable = false) boolean active = true;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }

    @Entity
    @Table(name = "material_stock", uniqueConstraints = @UniqueConstraint(name = "uk_material_stock", columnNames = { "material_id", "location_id" }))
    public static class StockRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(name = "material_id", nullable = false) Long materialId;
        @Column(name = "location_id", nullable = false) Long locationId;
        @Column(nullable = false, precision = 12, scale = 2) BigDecimal quantity;
    }

    @Entity
    @Table(name = "stock_movements")
    public static class MovementRow {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(name = "tenant_id", nullable = false) Long tenantId;
        @Column(name = "material_id", nullable = false) Long materialId;
        @Column(name = "location_id") Long locationId;
        @Column(nullable = false, precision = 12, scale = 2) BigDecimal quantity;
        @Column(nullable = false, length = 10) String kind;
        @Column(name = "project_id") Long projectId;
        @Column(length = 300) String note;
        @Column(name = "created_by_name", length = 120) String createdByName;
        @Column(name = "created_at", nullable = false) Instant createdAt;
    }
}
