package com.erp.backend.sms;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** sms_outbox; written with JDBC, mapped so the test database has the table. */
@Entity
@Table(name = "sms_outbox")
public class SmsRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "tenant_id", nullable = false)
    Long tenantId;
    @Column(name = "project_id")
    Long projectId;
    @Column(name = "dedupe_key", length = 120, unique = true)
    String dedupeKey;
    @Column(name = "to_number", nullable = false, length = 20)
    String toNumber;
    @Column(nullable = false, length = 11)
    String sender;
    @Column(nullable = false, length = 640)
    String body;
    @Column(nullable = false, length = 30)
    String purpose;
    @Column(nullable = false, length = 10)
    String status;
    @Column(nullable = false)
    int attempts;
    @Column(name = "next_attempt_at", nullable = false)
    Instant nextAttemptAt;
    @Column(name = "last_error", length = 500)
    String lastError;
    @Column(name = "provider_id", length = 100)
    String providerId;
    @Column(name = "created_at", nullable = false)
    Instant createdAt;
    @Column(name = "sent_at")
    Instant sentAt;
}
