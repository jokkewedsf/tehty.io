package com.erp.backend.provisioning;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.ProvisioningRun;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.ProvisioningRunRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AccountService;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.FinnishBusinessId;
import com.erp.backend.services.WorkTypeService;
import com.erp.backend.tenancy.CompanySlugs;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * Creates a customer company in one flow: the company and its address, default settings, the owner
 * (with a password from self-serve sign-up, or an invite to choose one), and a welcome email.
 *
 * <ul>
 *   <li>All of it happens in one transaction: a failure leaves no half-made company behind.</li>
 *   <li>Each request carries an idempotency key. Repeating a completed request returns the first
 *       result instead of creating a second company; a failed one can be retried with the same key.</li>
 *   <li>Every run is logged in provisioning_runs with its steps or its error, and a completed one in
 *       the audit log.</li>
 * </ul>
 */
@Service
public class ProvisioningService {

    /** A run left RUNNING longer than this (a crashed server) may be retried. */
    private static final Duration STALE = Duration.ofMinutes(5);
    /** Length of the free trial a new company starts with. */
    static final Duration TRIAL = Duration.ofDays(30);

    private final ProvisioningRunRepository runs;
    private final ProvisioningLog log;
    private final TenantRepository tenants;
    private final UserRepository users;
    private final AccountService accounts;
    private final WorkTypeService workTypes;
    private final TenantAddresses addresses;
    private final EmailOutbox outbox;
    private final AuditService audit;
    private final TransactionTemplate transactions;
    private final String appUrl;

    public ProvisioningService(ProvisioningRunRepository runs, ProvisioningLog log, TenantRepository tenants,
                               UserRepository users, AccountService accounts, WorkTypeService workTypes,
                               TenantAddresses addresses, EmailOutbox outbox, AuditService audit,
                               TransactionTemplate transactions, @Value("${app.public-url:}") String appUrl) {
        this.runs = runs;
        this.log = log;
        this.tenants = tenants;
        this.users = users;
        this.accounts = accounts;
        this.workTypes = workTypes;
        this.addresses = addresses;
        this.outbox = outbox;
        this.audit = audit;
        this.transactions = transactions;
        this.appUrl = appUrl.replaceAll("/+$", "");
    }

    /**
     * @param slug          the address to use; null picks one from the company name
     * @param ownerPassword the owner's password; null sends the owner an invite to choose one
     */
    public record Request(String idempotencyKey, String companyName, String businessId, String slug,
                          String ownerFirstName, String ownerLastName, String ownerEmail, String ownerPassword) {
    }

    /** {@code ownerInviteToken} is set only when this call created an owner invite. */
    public record Result(Long tenantId, String slug, String url, Long ownerUserId, String ownerInviteToken, boolean repeated) {
    }

    public Result provision(Request request) {
        String key = AccountService.required(request.idempotencyKey(), "Pyynnön tunniste puuttuu");
        if (key.length() > 100) throw new IllegalArgumentException("Pyynnön tunniste on liian pitkä");
        // Provisioning looks across companies on purpose: names, addresses and emails are unique.
        return TenantScope.asSystem(() -> run(key, request));
    }

    private Result run(String key, Request request) {
        Optional<ProvisioningRun> existing = runs.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            ProvisioningRun run = existing.get();
            if (run.getStatus() == ProvisioningRun.Status.COMPLETED) return repeated(run);
            if (run.getStatus() == ProvisioningRun.Status.RUNNING
                    && run.getUpdatedAt().isAfter(Instant.now().minus(STALE))) {
                throw new IllegalStateException("Sama pyyntö on jo käsittelyssä");
            }
        }
        ProvisioningRun run;
        try {
            run = log.start(existing.orElse(null), key, request.companyName(), request.ownerEmail());
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("Sama pyyntö on jo käsittelyssä");
        }
        StringBuilder steps = new StringBuilder();
        try {
            Result result = transactions.execute(status -> create(request, steps));
            log.complete(run.getId(), result.tenantId(), steps.toString());
            return result;
        } catch (RuntimeException e) {
            log.fail(run.getId(), steps.toString(), e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e;
        }
    }

    private Result create(Request request, StringBuilder steps) {
        String companyName = AccountService.required(request.companyName(), "Yrityksen nimi puuttuu");
        String businessId = AccountService.required(request.businessId(), "Y-tunnus puuttuu");
        if (!FinnishBusinessId.isValid(businessId)) throw new IllegalArgumentException("Y-tunnus ei ole kelvollinen");
        if (tenants.existsByNameIgnoreCase(companyName)) throw new IllegalStateException("Yritys on jo rekisteröity");
        String slug = chooseSlug(request.slug(), companyName);

        Tenant tenant = new Tenant();
        tenant.setName(companyName);
        tenant.setBusinessId(businessId.trim());
        tenant.setSubdomain(slug);
        tenant.setCreatedAt(Instant.now());
        tenant.setTrialEndsAt(Instant.now().plus(TRIAL));
        tenants.saveAndFlush(tenant);
        step(steps, "company created: id " + tenant.getId() + ", address " + slug);

        workTypes.createDefaults(tenant.getId());
        step(steps, "default settings: work types");

        Long ownerId = null;
        String inviteToken = null;
        String email = AccountService.normalizeEmail(request.ownerEmail());
        if (request.ownerPassword() != null) {
            User owner = accounts.createOwner(tenant, request.ownerFirstName(), request.ownerLastName(), email, request.ownerPassword());
            ownerId = owner.getId();
            step(steps, "owner created: user " + ownerId);
        } else {
            inviteToken = accounts.inviteOwner(tenant, request.ownerFirstName(), request.ownerLastName(), email).token();
            step(steps, "owner invited");
        }

        String url = loginUrl(tenant);
        outbox.queue(tenant.getId(), "welcome:" + tenant.getId(), email, "Tervetuloa Kenttään – " + companyName,
            welcomeEmail(request.ownerFirstName(), companyName, email, url, inviteToken));
        step(steps, "welcome email queued to " + email);

        audit.recordSystem(tenant.getId(), "tenant.provisioned", "Tenant", tenant.getId(),
            "Osoite " + slug + ", omistaja " + email + (inviteToken == null ? "" : " (kutsu)"));
        return new Result(tenant.getId(), slug, addresses.urlFor(tenant), ownerId, inviteToken, false);
    }

    private String chooseSlug(String requested, String companyName) {
        if (requested == null || requested.isBlank()) return addresses.freeSlugFor(companyName);
        String slug = CompanySlugs.normalize(requested);
        String problem = CompanySlugs.problem(slug);
        if (problem != null) throw new IllegalArgumentException(problem);
        if (addresses.taken(slug, null)) throw new IllegalStateException("Osoite on jo toisen yrityksen käytössä");
        return slug;
    }

    private Result repeated(ProvisioningRun run) {
        Tenant tenant = tenants.findById(run.getTenantId()).orElseThrow();
        Long ownerId = run.getOwnerEmail() == null ? null
            : users.findWithTenantByEmail(run.getOwnerEmail()).map(User::getId).orElse(null);
        return new Result(tenant.getId(), tenant.getSubdomain(), addresses.urlFor(tenant), ownerId, null, true);
    }

    /** Where the owner logs in: the company's own address, or the service's address without one. */
    private String loginUrl(Tenant tenant) {
        String url = addresses.urlFor(tenant);
        return url != null ? url : appUrl;
    }

    private static String welcomeEmail(String firstName, String companyName, String email, String url, String inviteToken) {
        String greeting = "Hei" + (firstName == null || firstName.isBlank() ? "" : " " + firstName.trim()) + ",\n\n";
        String body = greeting + companyName + " on nyt Kentässä.\n\n";
        if (inviteToken != null) {
            String link = (url.isEmpty() ? "" : url) + "/kutsu/?token=" + inviteToken;
            body += "Valitse salasana tunnukselle " + email + " tästä linkistä (voimassa 7 päivää):\n" + link + "\n\n";
        } else {
            body += "Kirjaudu tunnuksella " + email + (url.isEmpty() ? "." : " osoitteessa:\n" + url) + "\n\n";
        }
        body += (url.isEmpty() ? "" : "Tallenna osoite puhelimen kotinäytölle, niin Kenttä on aina käden ulottuvilla.\n\n")
            + "Terveisin\nKenttä";
        return body;
    }

    private static void step(StringBuilder steps, String text) {
        steps.append(DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC).toInstant()))
            .append(' ').append(text).append('\n');
    }
}
