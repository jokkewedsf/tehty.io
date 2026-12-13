package com.erp.backend.integrations;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

/** A company's connections and the transfer log (V26). */
public final class IntegrationRows {

    private IntegrationRows() {
    }

    @Entity(name = "IntegrationConnection")
    @Table(name = "integration_connections", uniqueConstraints = @UniqueConstraint(name = "uk_integration_connections", columnNames = {"tenant_id", "provider"}))
    @Getter
    @Setter
    public static class Connection {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 20)
        private String provider;
        /** FILE: transfers by Finvoice file. API: credentials saved for the live connection. */
        @Column(nullable = false, length = 10)
        private String mode;
        @Column(name = "credentials_encrypted", columnDefinition = "text")
        private String credentialsEncrypted;
        @Column(name = "connected_by_name", length = 160)
        private String connectedByName;
        @Column(name = "connected_at", nullable = false)
        private Instant connectedAt = Instant.now();
        @Column(name = "last_transfer_at")
        private Instant lastTransferAt;
        @Column(name = "last_error", length = 500)
        private String lastError;
    }

    @Entity(name = "IntegrationTransfer")
    @Table(name = "integration_transfers")
    @Getter
    @Setter
    public static class Transfer {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 20)
        private String provider;
        /** OUT (from Kenttä) or IN (into Kenttä). */
        @Column(nullable = false, length = 10)
        private String direction;
        @Column(name = "entity_type", nullable = false, length = 20)
        private String entityType;
        @Column(name = "entity_id")
        private Long entityId;
        @Column(name = "document_number", length = 60)
        private String documentNumber;
        /** DONE or FAILED. */
        @Column(nullable = false, length = 10)
        private String status;
        @Column(length = 500)
        private String message;
        @Column(name = "batch_name", length = 120)
        private String batchName;
        @Column(name = "created_by_name", length = 160)
        private String createdByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }
}
