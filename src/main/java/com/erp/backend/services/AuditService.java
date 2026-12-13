package com.erp.backend.services;

import com.erp.backend.platform.Impersonation;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.erp.backend.entities.AuditEntry;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.AuditEntryRepository;
import com.erp.backend.repositories.UserRepository;

/**
 * Writes the audit log: account and security events now (logins, sign-ups, invites, users,
 * company details), platform actions such as impersonation later. Never put passwords, tokens or
 * other secrets in the details.
 *
 * <p>Entries join the caller's transaction, so an action that is rolled back leaves no entry.
 */
@Service
public class AuditService {

    private final AuditEntryRepository entries;
    private final UserRepository users;

    public AuditService(AuditEntryRepository entries, UserRepository users) {
        this.entries = entries;
        this.users = users;
    }

    /** An action by the logged-in user, in their company. */
    @Transactional
    public void record(String action, String entityType, Object entityId, String details) {
        User actor = currentUser();
        record(actor, actor == null ? null : actor.getTenant().getId(), action, entityType, entityId, details);
    }

    /** An action by a known user outside a logged-in request (login, sign-up, accepting an invite). */
    @Transactional
    public void recordFor(User actor, String action, String details) {
        record(actor, actor.getTenant().getId(), action, "User", actor.getId(), details);
    }

    /**
     * A platform admin's action. {@code tenantId} is the company acted on, so it shows in that company's
     * own log too; null for platform-wide entries.
     */
    @Transactional
    public void recordPlatform(Long tenantId, String action, String entityType, Object entityId, String details) {
        record(currentUser(), tenantId, action, entityType, entityId, details);
    }

    /** A system action in a company, with no logged-in user (provisioning, platform jobs). */
    @Transactional
    public void recordSystem(Long tenantId, String action, String entityType, Object entityId, String details) {
        record(null, tenantId, action, entityType, entityId, details);
    }

    /** A failed login. The company is recorded when the email belongs to a user. */
    @Transactional
    public void recordFailedLogin(String email) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        AuditEntry entry = entry("auth.login_failed", "User", null, null);
        entry.setActorEmail(truncate(normalized, 200));
        users.findWithTenantByEmail(normalized).ifPresent(user -> {
            entry.setTenantId(user.getTenant().getId());
            entry.setActorUserId(user.getId());
        });
        entries.save(entry);
    }

    @Transactional(readOnly = true)
    public List<AuditEntry> latestPlatform(int limit) {
        return entries.findByTenantIdIsNullOrderByCreatedAtDescIdDesc(PageRequest.of(0, Math.max(1, Math.min(limit, 500))));
    }

    @Transactional(readOnly = true)
    public List<AuditEntry> latest(Long tenantId, int limit) {
        return entries.findByTenantIdOrderByCreatedAtDescIdDesc(tenantId, PageRequest.of(0, Math.max(1, Math.min(limit, 500))));
    }

    private void record(User actor, Long tenantId, String action, String entityType, Object entityId, String details) {
        AuditEntry entry = entry(action, entityType, entityId, details);
        entry.setTenantId(tenantId);
        Impersonation impersonation = Impersonation.current();
        if (impersonation != null) entry.setImpersonatorUserId(impersonation.adminUserId());
        if (actor != null) {
            entry.setActorUserId(actor.getId());
            entry.setActorEmail(truncate(actor.getEmail(), 200));
        }
        entries.save(entry);
    }

    private static AuditEntry entry(String action, String entityType, Object entityId, String details) {
        AuditEntry entry = new AuditEntry();
        entry.setCreatedAt(Instant.now());
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId == null ? null : truncate(String.valueOf(entityId), 100));
        entry.setDetails(truncate(details, 2000));
        entry.setIpAddress(truncate(clientAddress(), 64));
        return entry;
    }

    private static User currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof User user ? user : null;
    }

    /** The client's address; behind Render's proxy, server.forward-headers-strategy makes this the real one. */
    private static String clientAddress() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return request.getRemoteAddr();
        }
        return null;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
