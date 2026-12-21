package com.erp.backend.portal;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Rows of the customer portal and the website request form. */
public final class PortalRows {

    private PortalRows() {
    }

    @Entity(name = "RequestForm")
    @Table(name = "request_forms")
    @Getter
    @Setter
    public static class Form {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false, unique = true)
        private Long tenantId;
        @Column(name = "form_key", nullable = false, unique = true, length = 40)
        private String formKey;
        @Column(nullable = false)
        private boolean enabled;
        @Column(length = 1000)
        private String intro;
        /** One service per line. */
        @Column(length = 2000)
        private String services;
        @Column(length = 1000)
        private String thanks;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }

    @Entity(name = "CustomerPortalLink")
    @Table(name = "customer_portal_links")
    @Getter
    @Setter
    public static class Link {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "customer_id", nullable = false)
        private Long customerId;
        @Column(name = "token_hash", nullable = false, unique = true, length = 64)
        private String tokenHash;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "expires_at", nullable = false)
        private Instant expiresAt;
        @Column(name = "last_used_at")
        private Instant lastUsedAt;
    }
}
