package com.erp.backend.publicapi;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.billing.Plan;
import com.erp.backend.billing.Plans;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantScope;

/**
 * API keys for the public API (Yritys plan). A key is shown once when it is made; only its SHA-256 is
 * stored. A READ key acts as a read-only user, a WRITE key as an office user, in the company of the
 * owner who made it. Keys are sent in the X-Api-Key header.
 */
@Service
public class ApiKeys {

    public static final String HEADER = "X-Api-Key";
    private static final String PREFIX = "kt_";
    private static final SecureRandom RANDOM = new SecureRandom();

    public record KeyView(Long id, String name, String prefix, String access, String createdByName, Instant createdAt, Instant lastUsedAt, Instant revokedAt,
                          Instant expiresAt) {
        static KeyView of(ApiKeyRows k) {
            return new KeyView(k.getId(), k.getName(), k.getKeyPrefix(), k.getAccess(), k.getCreatedByName(), k.getCreatedAt(), k.getLastUsedAt(), k.getRevokedAt(),
                k.getExpiresAt());
        }
    }

    public record Created(KeyView key, String secret) {
    }

    private final ApiKeyRepository keys;
    private final UserRepository users;
    private final Plans plans;
    private final AuditService audit;

    public ApiKeys(ApiKeyRepository keys, UserRepository users, Plans plans, AuditService audit) {
        this.keys = keys;
        this.users = users;
        this.plans = plans;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<KeyView> list(User user) {
        requireOwner(user);
        return keys.findByTenantIdOrderByCreatedAtDesc(user.getTenant().getId()).stream().map(KeyView::of).toList();
    }

    @Transactional
    public Created create(User user, String name, String access) {
        return create(user, name, access, null);
    }

    /** A new key; with {@code expiresOn} it stops working at the end of that day (Finnish time). */
    @Transactional
    public Created create(User user, String name, String access, java.time.LocalDate expiresOn) {
        requireOwner(user);
        plans.require(user.getTenant(), Plan.Feature.INTEGRATIONS);
        if (name == null || name.isBlank() || name.length() > 120) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Anna avaimelle nimi.");
        if (!"READ".equals(access) && !"WRITE".equals(access)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Oikeus on READ tai WRITE.");
        byte[] bytes = new byte[30];
        RANDOM.nextBytes(bytes);
        String secret = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiKeyRows key = new ApiKeyRows();
        key.setTenantId(user.getTenant().getId());
        key.setName(name.strip());
        key.setKeyHash(hash(secret));
        key.setKeyPrefix(secret.substring(0, 10));
        key.setAccess(access);
        key.setCreatedByUserId(user.getId());
        key.setCreatedByName((user.getFirstName() + " " + user.getLastName()).strip());
        if (expiresOn != null) {
            if (!expiresOn.isAfter(java.time.LocalDate.now())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Voimassaolon pitää päättyä tulevaisuudessa.");
            key.setExpiresAt(expiresOn.plusDays(1).atStartOfDay(java.time.ZoneId.of("Europe/Helsinki")).toInstant());
        }
        keys.save(key);
        audit.record("API_KEY_CREATED", "ApiKey", key.getId(), key.getName() + " " + access);
        return new Created(KeyView.of(key), secret);
    }

    @Transactional
    public void revoke(User user, long id) {
        requireOwner(user);
        ApiKeyRows key = keys.findById(id).filter((k) -> k.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Avainta ei löydy."));
        if (key.getRevokedAt() == null) {
            key.setRevokedAt(Instant.now());
            keys.save(key);
            audit.record("API_KEY_REVOKED", "ApiKey", key.getId(), key.getName());
        }
    }

    /** The user a request with this key acts as; empty for an unknown, revoked or locked-out key. */
    public Optional<User> authenticate(String secret) {
        if (secret == null || !secret.startsWith(PREFIX) || secret.length() > 100) return Optional.empty();
        return TenantScope.asSystem(() -> keys.findByKeyHash(hash(secret)).filter((k) -> k.getRevokedAt() == null
            && (k.getExpiresAt() == null || k.getExpiresAt().isAfter(Instant.now()))).flatMap((k) -> {
            Optional<User> creator = users.findWithTenantById(k.getCreatedByUserId());
            if (creator.isEmpty() || !creator.get().getTenant().isActive() || !plans.of(creator.get().getTenant()).has(Plan.Feature.INTEGRATIONS)) {
                return Optional.<User>empty();
            }
            if (k.getLastUsedAt() == null || k.getLastUsedAt().isBefore(Instant.now().minus(Duration.ofMinutes(5)))) {
                k.setLastUsedAt(Instant.now());
                keys.save(k);
            }
            return Optional.of(User.apiPrincipal(creator.get(), "WRITE".equals(k.getAccess()) ? Role.OFFICE : Role.READ_ONLY, k.getName()));
        }));
    }

    static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void requireOwner(User user) {
        if (user.getRole() != Role.OWNER || user.isViaApiKey()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "API-avaimia hallitsee yrityksen omistaja.");
        }
    }
}
