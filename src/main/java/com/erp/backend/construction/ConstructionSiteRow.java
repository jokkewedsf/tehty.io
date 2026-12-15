package com.erp.backend.construction;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** construction_sites: one per job, its details as JSON. Written with JDBC; mapped for the test database. */
@Entity
@Table(name = "construction_sites")
public class ConstructionSiteRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "tenant_id", nullable = false)
    Long tenantId;
    @Column(name = "project_id", nullable = false, unique = true)
    Long projectId;
    @Column(nullable = false, length = 200000)
    String data;
    @Column(name = "updated_at", nullable = false)
    Instant updatedAt;
}
