package com.erp.backend.preferences;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** user_preferences; written with JDBC, mapped so the test database has the table. */
@Entity
@Table(name = "user_preferences", uniqueConstraints = @UniqueConstraint(name = "uk_user_preference", columnNames = { "user_id", "pref_key" }))
public class PreferenceRow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "tenant_id", nullable = false)
    Long tenantId;
    @Column(name = "user_id", nullable = false)
    Long userId;
    @Column(name = "pref_key", nullable = false, length = 40)
    String key;
    @Column(name = "pref_value", nullable = false, columnDefinition = "text")
    String value;
    @Column(name = "updated_at", nullable = false)
    Instant updatedAt;
}
