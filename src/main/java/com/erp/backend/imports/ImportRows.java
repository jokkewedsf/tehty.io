package com.erp.backend.imports;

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

/** Import batches, their changes (for rollback) and saved column mappings (V23). */
public final class ImportRows {

    private ImportRows() {
    }

    @Entity(name = "ImportBatch")
    @Table(name = "import_batches")
    @Getter
    @Setter
    public static class Batch {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 20)
        private String kind;
        @Column(name = "file_name")
        private String fileName;
        @Column(nullable = false, length = 20)
        private String status;
        @Column(name = "created_count", nullable = false)
        private int createdCount;
        @Column(name = "updated_count", nullable = false)
        private int updatedCount;
        @Column(name = "skipped_count", nullable = false)
        private int skippedCount;
        @Column(name = "error_count", nullable = false)
        private int errorCount;
        @Column(name = "created_by_name", length = 160)
        private String createdByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "rolled_back_at")
        private Instant rolledBackAt;
        @Column(name = "rolled_back_by_name", length = 160)
        private String rolledBackByName;
        @Column(name = "rollback_note", length = 500)
        private String rollbackNote;
    }

    @Entity(name = "ImportChange")
    @Table(name = "import_changes")
    @Getter
    @Setter
    public static class Change {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "batch_id", nullable = false)
        private Long batchId;
        @Column(name = "entity_id", nullable = false)
        private Long entityId;
        @Column(nullable = false, length = 10)
        private String action;
        @Column(name = "before_json", columnDefinition = "text")
        private String beforeJson;
    }

    @Entity(name = "ImportMapping")
    @Table(name = "import_mappings", uniqueConstraints = @UniqueConstraint(name = "uk_import_mappings_name", columnNames = {"tenant_id", "kind", "name"}))
    @Getter
    @Setter
    public static class Mapping {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 20)
        private String kind;
        @Column(nullable = false, length = 120)
        private String name;
        @Column(name = "header_signature", nullable = false, length = 64)
        private String headerSignature;
        @Column(name = "mapping_json", nullable = false, columnDefinition = "text")
        private String mappingJson;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }
}
