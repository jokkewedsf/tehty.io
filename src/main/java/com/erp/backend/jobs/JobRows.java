package com.erp.backend.jobs;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The job hub tables (V18). Rows refer to their job and company by id. */
public final class JobRows {

    private JobRows() {
    }

    @Entity(name = "JobContact")
    @Table(name = "job_contacts")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Contact {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(nullable = false, length = 120)
        private String name;
        @Column(length = 80)
        private String role;
        @Column(length = 40)
        private String phone;
        @Column(length = 320)
        private String email;
        @Column(nullable = false)
        private int position;
    }

    @Entity(name = "JobFile")
    @Table(name = "job_files")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class File {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(name = "complaint_id")
        private Long complaintId;
        @Column(nullable = false, length = 60)
        private String folder;
        @Column(name = "file_name", nullable = false, length = 200)
        private String fileName;
        @Column(name = "content_type", nullable = false, length = 100)
        private String contentType;
        @Column(name = "size_bytes", nullable = false)
        private long sizeBytes;
        @JdbcTypeCode(SqlTypes.VARBINARY)
        /** bytea in PostgreSQL (V18); the definition here is only for H2 in development and tests. */
        @Column(nullable = false, columnDefinition = "varbinary(20000000)")
        private byte[] data;
        @Column(name = "uploaded_by_id")
        private Long uploadedById;
        @Column(name = "uploaded_by_name", length = 120)
        private String uploadedByName;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    @Entity(name = "JobDiaryEntry")
    @Table(name = "job_diary_entries", uniqueConstraints = @UniqueConstraint(name = "uk_job_diary_day", columnNames = {"project_id", "entry_date"}))
    @Getter
    @Setter
    @NoArgsConstructor
    public static class DiaryEntry {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(name = "entry_date", nullable = false)
        private LocalDate entryDate;
        @Column(length = 200)
        private String weather;
        @Column(length = 500)
        private String workers;
        @Column(name = "work_done", length = 4000)
        private String workDone;
        @Column(length = 4000)
        private String deviations;
        @Column(name = "author_id")
        private Long authorId;
        @Column(name = "author_name", length = 120)
        private String authorName;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }

    @Entity(name = "JobSignoff")
    @Table(name = "job_signoffs")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Signoff {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        /** HANDOVER, INSPECTION, EXTRA_WORK or OTHER. */
        @Column(nullable = false, length = 20)
        private String kind;
        @Column(length = 2000)
        private String description;
        @Column(name = "signer_name", nullable = false, length = 120)
        private String signerName;
        @Column(name = "signature_data", nullable = false, columnDefinition = "text")
        private String signatureData;
        @Column(name = "signed_at", nullable = false)
        private Instant signedAt = Instant.now();
        @Column(name = "recorded_by_id")
        private Long recordedById;
        @Column(name = "recorded_by_name", length = 120)
        private String recordedByName;
    }

    @Entity(name = "JobComplaint")
    @Table(name = "job_complaints")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Complaint {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(nullable = false, length = 200)
        private String title;
        @Column(length = 4000)
        private String description;
        /** OPEN, IN_PROGRESS, RESOLVED or REJECTED. */
        @Column(nullable = false, length = 20)
        private String status = "OPEN";
        /** STAFF or CUSTOMER (sent from the customer's link). */
        @Column(nullable = false, length = 20)
        private String source = "STAFF";
        @Column(name = "reporter_name", length = 120)
        private String reporterName;
        @Column(name = "reporter_contact", length = 320)
        private String reporterContact;
        @Column(length = 4000)
        private String resolution;
        @Column(name = "created_by_id")
        private Long createdById;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "resolved_at")
        private Instant resolvedAt;
    }

    @Entity(name = "JobCost")
    @Table(name = "job_costs")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Cost {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(name = "cost_date", nullable = false)
        private LocalDate costDate;
        /** A CostType name: LABOUR, MATERIAL, SUBCONTRACT, EQUIPMENT or OTHER. */
        @Column(name = "cost_type", nullable = false, length = 20)
        private String costType;
        @Column(nullable = false, length = 300)
        private String description;
        @Column(nullable = false, precision = 12, scale = 2)
        private BigDecimal amount;
        @Column(name = "created_by_id")
        private Long createdById;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }
}
