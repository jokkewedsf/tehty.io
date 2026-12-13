package com.erp.backend.features;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Table mappings for the feature switches. Only here so that H2 (dev and tests), which builds its
 * schema from entities, has the tables V15 creates in PostgreSQL. FeatureFlags uses SQL directly.
 */
public final class FeatureFlagRows {

    private FeatureFlagRows() {
    }

    @Entity
    @Table(name = "platform_feature_flags")
    public static class PlatformFlag {
        @Id
        @Column(name = "flag_key", length = 60)
        private String flagKey;
        @Column(nullable = false)
        private boolean enabled;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }

    @Entity
    @Table(name = "tenant_feature_flags", uniqueConstraints = @UniqueConstraint(name = "uk_tenant_feature_flags",
        columnNames = {"tenant_id", "flag_key"}))
    public static class TenantFlag {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "flag_key", nullable = false, length = 60)
        private String flagKey;
        @Column(nullable = false)
        private boolean enabled;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }
}
