package com.erp.backend.platform;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.TokenService;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * Platform administration: every company with its status, plan and usage; creating, suspending,
 * deleting and restoring companies; support logins. Works across companies on purpose. Every change
 * is written to the platform's audit log and to the company's own.
 */
@Service
public class PlatformService {

    /** A deleted company can be restored for this long, then it is purged. */
    public static final Duration RESTORE_WINDOW = Duration.ofDays(30);
    private static final Logger log = LoggerFactory.getLogger(PlatformService.class);

    private final TenantRepository tenants;
    private final UserRepository users;
    private final ProvisioningService provisioning;
    private final TenantPurger purger;
    private final TokenService tokens;
    private final TenantAddresses addresses;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public PlatformService(TenantRepository tenants, UserRepository users, ProvisioningService provisioning, TenantPurger purger,
                           TokenService tokens, TenantAddresses addresses, AuditService audit, JdbcTemplate jdbc,
                           TransactionTemplate transactions) {
        this.tenants = tenants;
        this.users = users;
        this.provisioning = provisioning;
        this.purger = purger;
        this.tokens = tokens;
        this.addresses = addresses;
        this.audit = audit;
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public record Usage(int users, int activeUsers30d, int jobs, int invoicesThisMonth, double invoicedThisMonth,
                        long photoBytes, Instant lastActivity) {
        static final Usage NONE = new Usage(0, 0, 0, 0, 0, 0, null);
    }

    public record TenantRow(Tenant tenant, String url, Usage usage) {
    }

    public record SupportLogin(String token, Instant expiresAt, String url, User user) {
    }

    public List<TenantRow> list() {
        return system(() -> {
            Map<Long, Usage> usage = usage();
            return tenants.findAll().stream()
                .sorted(Comparator.comparing(Tenant::getId).reversed())
                .map(tenant -> new TenantRow(tenant, addresses.urlFor(tenant), usage.getOrDefault(tenant.getId(), Usage.NONE)))
                .toList();
        });
    }

    public TenantRow get(long tenantId) {
        return system(() -> {
            Tenant tenant = require(tenantId);
            return new TenantRow(tenant, addresses.urlFor(tenant), usage().getOrDefault(tenantId, Usage.NONE));
        });
    }

    public List<User> usersOf(long tenantId) {
        return system(() -> users.findByTenant(tenantId));
    }

    /** Creates a customer company; its owner gets an invite email to choose a password. */
    public ProvisioningService.Result create(String idempotencyKey, String companyName, String businessId, String slug,
                                             String ownerFirstName, String ownerLastName, String ownerEmail) {
        ProvisioningService.Result result = provisioning.provision(new ProvisioningService.Request(
            "platform:" + idempotencyKey, companyName, businessId, slug, ownerFirstName, ownerLastName, ownerEmail, null));
        if (!result.repeated()) {
            audit.recordPlatform(null, "platform.tenant_created", "Tenant", result.tenantId(), companyName + " (" + result.slug() + ")");
        }
        return result;
    }

    public Tenant suspend(long tenantId, String reason) {
        String why = reason == null || reason.isBlank() ? null : reason.trim();
        if (why == null) throw new IllegalArgumentException("Kirjoita syy");
        return change(tenantId, "platform.tenant_suspended", why, tenant -> {
            if (tenant.getStatus() != Tenant.Status.ACTIVE) throw new IllegalStateException("Vain aktiivisen yrityksen voi jäädyttää");
            tenant.setStatus(Tenant.Status.SUSPENDED);
            tenant.setSuspendedAt(Instant.now());
            tenant.setSuspendedReason(why.length() > 500 ? why.substring(0, 500) : why);
        });
    }

    public Tenant resume(long tenantId) {
        return change(tenantId, "platform.tenant_resumed", null, tenant -> {
            if (tenant.getStatus() != Tenant.Status.SUSPENDED) throw new IllegalStateException("Yritys ei ole jäädytetty");
            tenant.setStatus(Tenant.Status.ACTIVE);
            tenant.setSuspendedAt(null);
            tenant.setSuspendedReason(null);
        });
    }

    /** Deletes a company: it disappears at once and is purged after the restore window. */
    public Tenant delete(long tenantId, String confirmName) {
        return change(tenantId, "platform.tenant_deleted", null, tenant -> {
            requireName(tenant, confirmName);
            if (tenant.getStatus() == Tenant.Status.DELETED) throw new IllegalStateException("Yritys on jo poistettu");
            tenant.setStatus(Tenant.Status.DELETED);
            tenant.setDeletedAt(Instant.now());
        });
    }

    /** The company's owner deletes it (Asetukset > Tietosuoja): same 30-day restore window as a platform delete. */
    public Tenant deleteByOwner(long tenantId, String confirmName, String ownerEmail) {
        return change(tenantId, "company.deleted_by_owner", "omistaja " + ownerEmail, tenant -> {
            requireName(tenant, confirmName);
            if (tenant.getStatus() == Tenant.Status.DELETED) throw new IllegalStateException("Yritys on jo poistettu");
            tenant.setStatus(Tenant.Status.DELETED);
            tenant.setDeletedAt(Instant.now());
        });
    }

    public Tenant restore(long tenantId) {
        return change(tenantId, "platform.tenant_restored", null, tenant -> {
            if (tenant.getStatus() != Tenant.Status.DELETED) throw new IllegalStateException("Yritystä ei ole poistettu");
            tenant.setStatus(Tenant.Status.ACTIVE);
            tenant.setDeletedAt(null);
        });
    }

    /** Removes a deleted company's data for good, without waiting for the restore window. */
    public Map<String, Integer> purge(long tenantId, String confirmName) {
        Tenant tenant = system(() -> require(tenantId));
        requireName(tenant, confirmName);
        if (tenant.getStatus() != Tenant.Status.DELETED) throw new IllegalStateException("Poista yritys ensin");
        return purgeNow(tenant, "platform.tenant_purged");
    }

    /** Purges companies deleted longer ago than the restore window. Runs nightly. */
    @Scheduled(cron = "${app.platform.purge-cron:0 30 3 * * *}")
    public int purgeExpired() {
        Instant cutoff = Instant.now().minus(RESTORE_WINDOW);
        List<Tenant> expired = system(() -> tenants.findAll().stream()
            .filter(tenant -> tenant.getStatus() == Tenant.Status.DELETED && tenant.getDeletedAt() != null
                && tenant.getDeletedAt().isBefore(cutoff))
            .toList());
        expired.forEach(tenant -> purgeNow(tenant, "platform.tenant_purged_automatically"));
        return expired.size();
    }

    private Map<String, Integer> purgeNow(Tenant tenant, String action) {
        Map<String, Integer> deleted = system(() -> transactions.execute(status -> {
            Map<String, Integer> rows = purger.purge(tenant.getId());
            // The record of the purge is a platform entry: the company's own log is gone with it.
            audit.recordPlatform(null, action, "Tenant", tenant.getId(), tenant.getName() + " (" + tenant.getSubdomain() + "), "
                + rows.values().stream().mapToInt(Integer::intValue).sum() + " riviä");
            return rows;
        }));
        addresses.forgetCachedHosts();
        log.info("Purged company {} ({}): {}", tenant.getId(), tenant.getName(), deleted);
        return deleted;
    }

    /** A 30-minute login as one of the company's users, for support. Recorded in both audit logs. */
    public SupportLogin impersonate(long tenantId, Long userId, String reason, User admin) {
        String why = reason == null || reason.isBlank() ? null : reason.trim();
        if (why == null) throw new IllegalArgumentException("Kirjoita syy");
        return system(() -> transactions.execute(status -> {
            Tenant tenant = require(tenantId);
            if (!tenant.isActive()) throw new IllegalStateException("Yritys ei ole aktiivinen");
            User user = (userId == null
                    ? users.findByTenant(tenantId).stream().filter(candidate -> candidate.getRole().name().equals("OWNER") && candidate.isEnabled()).findFirst()
                    : users.findByIdAndTenantId(userId, tenantId).filter(User::isEnabled))
                .orElseThrow(() -> new IllegalArgumentException("Käyttäjää ei löydy"));
            TokenService.IssuedToken token = tokens.issueImpersonation(user, admin);
            String details = "Tukikirjautuminen käyttäjänä " + user.getEmail() + ": " + why;
            audit.recordPlatform(null, "platform.impersonation_started", "User", user.getId(), tenant.getName() + ": " + details);
            audit.recordPlatform(tenantId, "platform.impersonation_started", "User", user.getId(), details);
            return new SupportLogin(token.value(), token.expiresAt(), addresses.linkBase(tenant), user);
        }));
    }

    private Tenant change(long tenantId, String action, String details, java.util.function.Consumer<Tenant> update) {
        Tenant changed = system(() -> transactions.execute(status -> {
            Tenant tenant = require(tenantId);
            update.accept(tenant);
            tenants.save(tenant);
            audit.recordPlatform(null, action, "Tenant", tenant.getId(), tenant.getName() + (details == null ? "" : ": " + details));
            audit.recordPlatform(tenant.getId(), action, "Tenant", tenant.getId(), details);
            return tenant;
        }));
        addresses.forgetCachedHosts();
        return changed;
    }

    private Tenant require(long tenantId) {
        return tenants.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
    }

    private static void requireName(Tenant tenant, String confirmName) {
        if (confirmName == null || !confirmName.trim().equalsIgnoreCase(tenant.getName().trim())) {
            throw new IllegalArgumentException("Vahvista kirjoittamalla yrityksen nimi");
        }
    }

    /** Usage figures for every company, in a few grouped queries. */
    private Map<Long, Usage> usage() {
        Map<Long, int[]> counts = new HashMap<>();
        Map<Long, Double> invoiced = new HashMap<>();
        Map<Long, Long> photos = new HashMap<>();
        Map<Long, Instant> activity = new HashMap<>();
        Instant monthAgo = Instant.now().minus(Duration.ofDays(30));
        LocalDate monthStart = LocalDate.now(ZoneId.of("Europe/Helsinki")).withDayOfMonth(1);
        jdbc.query("select tenant_id, count(*), sum(case when last_login_at > ? then 1 else 0 end) from users group by tenant_id",
            row -> { int[] c = counts.computeIfAbsent(row.getLong(1), id -> new int[4]); c[0] = row.getInt(2); c[1] = row.getInt(3); },
            java.sql.Timestamp.from(monthAgo));
        jdbc.query("select tenant_id, count(*), sum(coalesce(length(photos_json), 0) + coalesce(length(signature_data), 0)) from projects group by tenant_id",
            row -> { counts.computeIfAbsent(row.getLong(1), id -> new int[4])[2] = row.getInt(2); photos.put(row.getLong(1), row.getLong(3)); });
        jdbc.query("select tenant_id, count(*), coalesce(sum(total), 0) from invoices where issue_date >= ? group by tenant_id",
            row -> { counts.computeIfAbsent(row.getLong(1), id -> new int[4])[3] = row.getInt(2); invoiced.put(row.getLong(1), row.getDouble(3)); },
            java.sql.Date.valueOf(monthStart));
        jdbc.query("select tenant_id, max(created_at) from audit_log where tenant_id is not null group by tenant_id",
            row -> { java.sql.Timestamp at = row.getTimestamp(2); if (at != null) activity.put(row.getLong(1), at.toInstant()); });
        Map<Long, Usage> usage = new HashMap<>();
        for (Long id : union(counts.keySet(), activity.keySet())) {
            int[] c = counts.getOrDefault(id, new int[4]);
            usage.put(id, new Usage(c[0], c[1], c[2], c[3], invoiced.getOrDefault(id, 0.0), photos.getOrDefault(id, 0L), activity.get(id)));
        }
        return usage;
    }

    private static <T> java.util.Set<T> union(java.util.Set<T> a, java.util.Set<T> b) {
        java.util.Set<T> all = new java.util.HashSet<>(a);
        all.addAll(b);
        return all;
    }

    private static <T> T system(Supplier<T> work) {
        return TenantScope.asSystem(work);
    }
}
