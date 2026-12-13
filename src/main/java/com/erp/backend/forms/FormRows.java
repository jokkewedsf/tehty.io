package com.erp.backend.forms;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The form tables (V19). */
public final class FormRows {

    private FormRows() {
    }

    @Entity(name = "FormTemplate")
    @Table(name = "form_templates")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Template {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(nullable = false, length = 120)
        private String name;
        @Column(length = 500)
        private String description;
        @Column(name = "fields_json", nullable = false, columnDefinition = "text")
        private String fieldsJson;
        @Column(nullable = false)
        private boolean archived;
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }

    /** A form on a job. Its fields are copied from the template, so editing a template never changes filled forms. */
    @Entity(name = "JobForm")
    @Table(name = "job_forms")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class JobForm {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        /** "builtin:painekoe" or "company:12". */
        @Column(name = "template_key", nullable = false, length = 60)
        private String templateKey;
        @Column(nullable = false, length = 120)
        private String name;
        @Column(name = "fields_json", nullable = false, columnDefinition = "text")
        private String fieldsJson;
        @Column(name = "values_json", nullable = false, columnDefinition = "text")
        private String valuesJson = "{}";
        /** DRAFT or DONE. */
        @Column(nullable = false, length = 20)
        private String status = "DRAFT";
        @Column(name = "created_by_name", length = 120)
        private String createdByName;
        @Column(name = "updated_by_name", length = 120)
        private String updatedByName;
        @Column(name = "completed_at")
        private Instant completedAt;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }
}
