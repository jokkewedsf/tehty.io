package com.erp.backend.entities;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** A stored answer to a write sent with an Idempotency-Key. Written and read by IdempotencyFilter. */
@Entity
@Table(name = "idempotent_requests", uniqueConstraints = @UniqueConstraint(name = "uk_idempotent_requests_key",
    columnNames = {"tenant_id", "idempotency_key"}))
@Getter
@NoArgsConstructor
public class IdempotentRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(nullable = false, length = 100)
    private String idempotencyKey;

    @Column(nullable = false, length = 10)
    private String method;

    @Column(nullable = false, length = 500)
    private String path;

    @Column(nullable = false)
    private int status;

    @Column(length = 100)
    private String contentType;

    @Column(columnDefinition = "text")
    private String body;

    @Column(nullable = false)
    private Instant createdAt;
}
