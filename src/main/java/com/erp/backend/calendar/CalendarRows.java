package com.erp.backend.calendar;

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
import lombok.Setter;

/** The calendar tables (V17). Plain ids instead of associations: the calendar code works by id. */
public final class CalendarRows {

    private CalendarRows() {
    }

    public enum Provider { GOOGLE, MICROSOFT }

    /** A user's personal feed link. The token is stored hashed (for lookup) and encrypted (to show again). */
    @Entity(name = "CalendarFeed")
    @Table(name = "calendar_feeds", uniqueConstraints = {
        @UniqueConstraint(name = "uk_calendar_feeds_user", columnNames = "user_id"),
        @UniqueConstraint(name = "uk_calendar_feeds_token", columnNames = "token_hash")})
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Feed {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false)
        private Long userId;
        @Column(name = "token_hash", nullable = false, length = 64)
        private String tokenHash;
        @Column(name = "token_secret", nullable = false, columnDefinition = "text")
        private String tokenSecret;
        /** MINE: the user's own visits and cards; ALL: every visit in the company (office only). */
        @Column(nullable = false, length = 10)
        private String scope;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "last_used_at")
        private Instant lastUsedAt;
    }

    @Entity(name = "CalendarConnection")
    @Table(name = "calendar_connections", uniqueConstraints =
        @UniqueConstraint(name = "uk_calendar_connections_user", columnNames = {"user_id", "provider"}))
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Connection {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false)
        private Long userId;
        @Column(nullable = false, length = 20)
        @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
        private Provider provider;
        @Column(name = "account_email", length = 320)
        private String accountEmail;
        /** Encrypted with SecretCipher. */
        @Column(name = "access_token", nullable = false, columnDefinition = "text")
        private String accessToken;
        /** Encrypted with SecretCipher. */
        @Column(name = "refresh_token", columnDefinition = "text")
        private String refreshToken;
        @Column(name = "expires_at")
        private Instant expiresAt;
        /** ACTIVE, or ERROR when the provider refused us and the user must connect again. */
        @Column(nullable = false, length = 20)
        private String status = "ACTIVE";
        @Column(name = "last_sync_at")
        private Instant lastSyncAt;
        @Column(name = "last_error", length = 500)
        private String lastError;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    /** Which visit became which event in the connected calendar, and what it looked like when sent. */
    @Entity(name = "CalendarEventLink")
    @Table(name = "calendar_event_links", uniqueConstraints =
        @UniqueConstraint(name = "uk_calendar_event_links", columnNames = {"connection_id", "project_id"}))
    @Getter
    @Setter
    @NoArgsConstructor
    public static class EventLink {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "connection_id", nullable = false)
        private Long connectionId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(name = "external_id", nullable = false, length = 400)
        private String externalId;
        @Column(name = "content_hash", nullable = false, length = 64)
        private String contentHash;
        @Column(name = "starts_at", nullable = false)
        private Instant startsAt;
    }

    /** A pending OAuth sign-in: single use, ten minutes. Only the hash of the state is stored. */
    @Entity(name = "CalendarOAuthState")
    @Table(name = "calendar_oauth_states", uniqueConstraints =
        @UniqueConstraint(name = "uk_calendar_oauth_states", columnNames = "state_hash"))
    @Getter
    @Setter
    @NoArgsConstructor
    public static class OAuthState {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false)
        private Long userId;
        @Column(nullable = false, length = 20)
        @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
        private Provider provider;
        @Column(name = "state_hash", nullable = false, length = 64)
        private String stateHash;
        @Column(name = "expires_at", nullable = false)
        private Instant expiresAt;
    }
}
