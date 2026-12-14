package com.erp.backend.settings;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** The stored settings document (V33); read and written as JSON by CompanySettingsService. */
@Entity(name = "CompanySettingsRow")
@Table(name = "company_settings")
@Getter
@Setter
public class CompanySettingsRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "tenant_id", nullable = false, unique = true)
    private Long tenantId;
    @Column(nullable = false, columnDefinition = "text")
    private String settings;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
