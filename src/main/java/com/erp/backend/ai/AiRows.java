package com.erp.backend.ai;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Table mappings for the AI tables. Only here so that H2 (dev and tests), which builds its schema
 * from entities, has the tables V22 creates in PostgreSQL. The AI code uses SQL directly.
 */
public final class AiRows {

    private AiRows() {
    }

    @Entity(name = "AiRun")
    @Table(name = "ai_runs")
    public static class Run {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id")
        private Long tenantId;
        @Column(name = "user_id")
        private Long userId;
        @Column(name = "user_name", length = 160)
        private String userName;
        @Column(nullable = false, length = 40)
        private String feature;
        @Column(name = "project_id")
        private Long projectId;
        @Column(nullable = false, length = 30)
        private String provider;
        @Column(length = 80)
        private String model;
        @Column(nullable = false, length = 20)
        private String status;
        @Column(length = 500)
        private String error;
        @Column(name = "input_tokens", nullable = false)
        private long inputTokens;
        @Column(name = "output_tokens", nullable = false)
        private long outputTokens;
        @Column(name = "cache_read_tokens", nullable = false)
        private long cacheReadTokens;
        @Column(name = "cache_write_tokens", nullable = false)
        private long cacheWriteTokens;
        @Column(name = "cost_micro_usd", nullable = false)
        private long costMicroUsd;
        @Column(name = "duration_ms", nullable = false)
        private long durationMs;
        @Column(name = "output_json", columnDefinition = "text")
        private String outputJson;
        @Column(length = 20)
        private String decision;
        @Column(name = "decided_by", length = 160)
        private String decidedBy;
        @Column(name = "decided_at")
        private Instant decidedAt;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt;
    }

    @Entity(name = "AiFeatureSetting")
    @Table(name = "ai_feature_settings")
    public static class Setting {
        @Id
        @Column(length = 40)
        private String feature;
        @Column(nullable = false)
        private boolean enabled;
        @Column(length = 80)
        private String model;
        @Column(length = 10)
        private String effort;
        @Column(columnDefinition = "text")
        private String prompt;
        @Column(name = "updated_by", length = 160)
        private String updatedBy;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt;
    }
}
