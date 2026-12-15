package com.erp.backend.push;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** device_tokens; written with JDBC, mapped so the test database has the table. */
@Entity
@Table(name = "device_tokens")
public class DeviceRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "tenant_id", nullable = false)
    Long tenantId;
    @Column(name = "user_id", nullable = false)
    Long userId;
    @Column(nullable = false, length = 10)
    String platform;
    @Column(nullable = false, length = 400, unique = true)
    String token;
    @Column(name = "created_at", nullable = false)
    Instant createdAt;
    @Column(name = "last_seen_at", nullable = false)
    Instant lastSeenAt;
}
