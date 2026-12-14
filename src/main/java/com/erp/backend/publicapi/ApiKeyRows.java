package com.erp.backend.publicapi;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** An API key (only its hash is stored) (V28). */
@Entity(name = "ApiKey")
@Table(name = "api_keys")
@Getter
@Setter
public class ApiKeyRows {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(name = "key_hash", nullable = false, unique = true, length = 64)
    private String keyHash;
    @Column(name = "key_prefix", nullable = false, length = 16)
    private String keyPrefix;
    /** READ or WRITE. */
    @Column(nullable = false, length = 10)
    private String access;
    @Column(name = "created_by_user_id", nullable = false)
    private Long createdByUserId;
    @Column(name = "created_by_name", length = 160)
    private String createdByName;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "last_used_at")
    private Instant lastUsedAt;
    @Column(name = "revoked_at")
    private Instant revokedAt;
    /** The key stops working after this (V33); empty means no expiry. */
    @Column(name = "expires_at")
    private Instant expiresAt;
}
