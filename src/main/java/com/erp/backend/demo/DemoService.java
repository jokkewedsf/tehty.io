package com.erp.backend.demo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.platform.TenantPurger;
import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.seed.SeedImporter;
import com.erp.backend.seed.SeedTemplates;
import com.erp.backend.seed.SeedValidator;
import com.erp.backend.seed.TenantSeed;
import com.erp.backend.services.AccountService;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.FinnishBusinessId;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * Sales demos: each demo is its own company with industry sample data, marked demo, so it never mixes
 * with real data. It can be reset to its starting state, shared with a prospect through a link that
 * logs them in, and it is deleted when it expires. Demo people have .invalid addresses, so a demo
 * never sends email.
 */
@Service
public class DemoService {

    public static final int DEFAULT_DAYS = 14;
    public static final int MAX_DAYS = 90;
    private static final Logger log = LoggerFactory.getLogger(DemoService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SeedTemplates templates;
    private final SeedImporter importer;
    private final ProvisioningService provisioning;
    private final TenantPurger purger;
    private final com.erp.backend.boards.DemoBoards demoBoards;
    private final com.erp.backend.jobs.DemoJobHub demoJobHub;
    private final TenantRepository tenants;
    private final UserRepository users;
    private final AccountService accounts;
    private final TenantAddresses addresses;
    private final AuditService audit;
    private final TransactionTemplate transactions;

    public DemoService(SeedTemplates templates, SeedImporter importer, ProvisioningService provisioning, TenantPurger purger,
                       TenantRepository tenants, UserRepository users, AccountService accounts, TenantAddresses addresses,
                       AuditService audit, TransactionTemplate transactions, com.erp.backend.boards.DemoBoards demoBoards,
                       com.erp.backend.jobs.DemoJobHub demoJobHub) {
        this.demoBoards = demoBoards;
        this.demoJobHub = demoJobHub;
        this.templates = templates;
        this.importer = importer;
        this.provisioning = provisioning;
        this.purger = purger;
        this.tenants = tenants;
        this.users = users;
        this.accounts = accounts;
        this.addresses = addresses;
        this.audit = audit;
        this.transactions = transactions;
    }

    /** What a prospect's demo is made of. {@code info} is optional: without it the template is used as is. */
    public record Request(String industry, DemoPersonalizer.CompanyInfo info, Integer days) {
    }

    /** {@code shareLink} is shown once; only its hash is stored. */
    public record Created(Tenant tenant, String shareLink) {
    }

    public Created create(Request request) {
        TenantSeed seed = DemoPersonalizer.apply(templates.template(request.industry()), request.info());
        SeedValidator.requireValid(seed);
        int days = clampDays(request.days());
        String businessId = seed.company().businessId() != null && FinnishBusinessId.isValid(seed.company().businessId())
            ? seed.company().businessId() : "0112038-9";
        String name = uniqueName(seed.company().name());
        String slug = addresses.freeSlugFor("demo " + seed.company().name());
        ProvisioningService.Result result = provisioning.provision(new ProvisioningService.Request("demo:" + UUID.randomUUID(),
            name, businessId, slug, OWNER_FIRST, OWNER_LAST, ownerEmail(slug), randomPassword()));
        try {
            String json = templates.write(seed);
            system(() -> transactions.execute(status -> {
                Tenant tenant = tenants.findById(result.tenantId()).orElseThrow();
                tenant.setDemo(true);
                tenant.setDemoIndustry(seed.company().industry());
                tenant.setDemoExpiresAt(Instant.now().plus(Duration.ofDays(days)));
                tenant.setDemoSeed(json);
                tenant.setPlan("DEMO");
                tenant.setTrialEndsAt(null);
                tenants.save(tenant);
                importer.importInto(tenant.getId(), seed);
                demoBoards.fill(tenant.getId());
                demoJobHub.fill(tenant.getId());
                return null;
            }));
        } catch (RuntimeException e) {
            // A demo that could not be filled is removed whole.
            purger.purge(result.tenantId());
            throw e;
        }
        String link = newShareLink(result.tenantId());
        Tenant tenant = system(() -> tenants.findById(result.tenantId()).orElseThrow());
        audit.recordPlatform(null, "platform.demo_created", "Tenant", tenant.getId(),
            tenant.getName() + " (" + SeedTemplates.INDUSTRIES.get(tenant.getDemoIndustry()) + ", " + days + " pv)");
        return new Created(tenant, link);
    }

    /** Puts the demo back to its starting state, with today's dates. Returns the owner (a new user). */
    public User reset(long tenantId) {
        User owner = system(() -> transactions.execute(status -> {
            Tenant tenant = requireDemo(tenantId);
            purger.purgeData(tenantId);
            User newOwner = accounts.createOwner(tenant, OWNER_FIRST, OWNER_LAST, ownerEmail(tenant.getSubdomain()), randomPassword());
            importer.importInto(tenantId, templates.read(tenant.getDemoSeed()));
            demoBoards.fill(tenantId);
            demoJobHub.fill(tenantId);
            return newOwner;
        }));
        audit.recordPlatform(tenantId, "demo.reset", "Tenant", tenantId, null);
        return owner;
    }

    public Tenant extend(long tenantId, int days) {
        Tenant tenant = system(() -> transactions.execute(status -> {
            Tenant demo = requireDemo(tenantId);
            Instant from = demo.getDemoExpiresAt() == null || demo.getDemoExpiresAt().isBefore(Instant.now()) ? Instant.now() : demo.getDemoExpiresAt();
            Instant until = from.plus(Duration.ofDays(clampDays(days)));
            if (until.isAfter(Instant.now().plus(Duration.ofDays(MAX_DAYS)))) until = Instant.now().plus(Duration.ofDays(MAX_DAYS));
            demo.setDemoExpiresAt(until);
            return tenants.save(demo);
        }));
        audit.recordPlatform(null, "platform.demo_extended", "Tenant", tenantId, tenant.getName() + " → " + tenant.getDemoExpiresAt());
        return tenant;
    }

    public void delete(long tenantId) {
        Tenant tenant = system(() -> requireDemo(tenantId));
        purger.purge(tenantId);
        addresses.forgetCachedHosts();
        audit.recordPlatform(null, "platform.demo_deleted", "Tenant", tenantId, tenant.getName());
    }

    /** A new share link; the previous one stops working. */
    public String newShareLink(long tenantId) {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Tenant tenant = system(() -> transactions.execute(status -> {
            Tenant demo = requireDemo(tenantId);
            demo.setDemoShareTokenHash(hash(token));
            return tenants.save(demo);
        }));
        return addresses.linkBase(tenant) + "/demo/?k=" + token;
    }

    /**
     * The user a share link logs in: the owner, or a technician to show the phone view. Null when the
     * link is unknown, the demo has expired or is not active.
     */
    public User userForShareLink(String token, boolean asTechnician) {
        if (token == null || token.isBlank()) return null;
        return system(() -> tenants.findByDemoShareTokenHash(hash(token))
            .filter(Tenant::isDemo)
            .filter(Tenant::isActive)
            .filter(tenant -> tenant.getDemoExpiresAt() != null && tenant.getDemoExpiresAt().isAfter(Instant.now()))
            .flatMap(tenant -> users.findByTenant(tenant.getId()).stream()
                .filter(User::isEnabled)
                .filter(user -> asTechnician ? user.getRole() == Role.TECHNICIAN : user.getRole() == Role.OWNER)
                .findFirst())
            .flatMap(user -> users.findWithTenantById(user.getId()))
            .orElse(null));
    }

    /** Deletes demos past their expiry. Runs nightly. */
    @Scheduled(cron = "${app.demo.expire-cron:0 45 3 * * *}")
    public int deleteExpired() {
        List<Long> expired = system(() -> tenants.findAll().stream()
            .filter(Tenant::isDemo)
            .filter(tenant -> tenant.getDemoExpiresAt() != null && tenant.getDemoExpiresAt().isBefore(Instant.now()))
            .map(Tenant::getId)
            .toList());
        for (Long id : expired) {
            Tenant tenant = system(() -> tenants.findById(id).orElseThrow());
            purger.purge(id);
            audit.recordPlatform(null, "platform.demo_expired", "Tenant", id, tenant.getName());
            log.info("Deleted expired demo {} ({})", id, tenant.getName());
        }
        if (!expired.isEmpty()) addresses.forgetCachedHosts();
        return expired.size();
    }

    private static final String OWNER_FIRST = "Elina";
    private static final String OWNER_LAST = "Esimerkki";

    private Tenant requireDemo(long tenantId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        if (!tenant.isDemo()) throw new IllegalStateException("Yritys ei ole demo");
        return tenant;
    }

    /** Company names are unique; a second demo of the same company gets "(demo 2)" and so on. */
    private String uniqueName(String name) {
        for (int n = 1; ; n++) {
            String candidate = name + (n == 1 ? " (demo)" : " (demo " + n + ")");
            if (!system(() -> tenants.existsByNameIgnoreCase(candidate))) return candidate;
        }
    }

    private static String ownerEmail(String slug) {
        return "omistaja@" + slug + ".invalid";
    }

    private static String randomPassword() {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static int clampDays(Integer days) {
        return days == null ? DEFAULT_DAYS : Math.max(1, Math.min(days, MAX_DAYS));
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T system(Supplier<T> work) {
        return TenantScope.asSystem(work);
    }
}
