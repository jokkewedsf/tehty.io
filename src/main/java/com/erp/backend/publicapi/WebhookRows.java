package com.erp.backend.publicapi;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Webhook subscriptions and their delivery outbox (V28). */
public final class WebhookRows {

    private WebhookRows() {
    }

    @Entity(name = "Webhook")
    @Table(name = "webhooks")
    @Getter
    @Setter
    public static class Hook {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 500)
        private String url;
        /** Comma-separated event names. */
        @Column(nullable = false, length = 500)
        private String events;
        @Column(name = "secret_encrypted", nullable = false, columnDefinition = "text")
        private String secretEncrypted;
        @Column(nullable = false)
        private boolean active = true;
        @Column(name = "created_by_name", length = 160)
        private String createdByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    @Entity(name = "WebhookDelivery")
    @Table(name = "webhook_deliveries")
    @Getter
    @Setter
    public static class Delivery {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "webhook_id", nullable = false)
        private Long webhookId;
        @Column(nullable = false, length = 60)
        private String event;
        @Column(nullable = false, columnDefinition = "text")
        private String payload;
        /** PENDING, DELIVERED or FAILED. */
        @Column(nullable = false, length = 10)
        private String status = "PENDING";
        @Column(nullable = false)
        private int attempts;
        @Column(name = "next_attempt_at", nullable = false)
        private Instant nextAttemptAt = Instant.now();
        @Column(name = "last_status_code")
        private Integer lastStatusCode;
        @Column(name = "last_error", length = 500)
        private String lastError;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "delivered_at")
        private Instant deliveredAt;
    }
}
