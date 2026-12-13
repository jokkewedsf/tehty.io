package com.erp.backend.controllers;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.AuditEntry;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.platform.PlatformService;
import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantAddresses;

/** Platform administration. Platform admins only (see SecurityConfig: /api/platform/**). */
@RestController
@RequestMapping("/api/platform")
public class PlatformController {

    private final PlatformService platform;
    private final AuditService audit;
    private final TenantAddresses addresses;
    private final CurrentTenant currentTenant;

    public PlatformController(PlatformService platform, AuditService audit, TenantAddresses addresses, CurrentTenant currentTenant) {
        this.platform = platform;
        this.audit = audit;
        this.addresses = addresses;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/tenants")
    public List<TenantSummary> tenants() {
        return platform.list().stream().map(TenantSummary::from).toList();
    }

    @GetMapping("/tenants/{id}")
    public TenantDetail tenant(@PathVariable long id) {
        PlatformService.TenantRow row = platform.get(id);
        List<UserRow> users = platform.usersOf(id).stream().map(UserRow::from).toList();
        List<AuditRow> log = com.erp.backend.tenancy.TenantScope.asSystem(() -> audit.latest(id, 50)).stream().map(AuditRow::from).toList();
        return new TenantDetail(TenantSummary.from(row), users, log);
    }

    /** Creates a customer company. The owner gets an email invite; the link is also returned once. */
    @PostMapping("/tenants")
    public ResponseEntity<Created> create(@RequestBody NewTenant request,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        ProvisioningService.Result result = platform.create(key == null || key.isBlank() ? UUID.randomUUID().toString() : key,
            request.companyName(), request.businessId(), request.slug(),
            request.ownerFirstName(), request.ownerLastName(), request.ownerEmail());
        Tenant tenant = platform.get(result.tenantId()).tenant();
        String inviteLink = result.ownerInviteToken() == null ? null
            : addresses.linkBase(tenant) + "/kutsu/?token=" + result.ownerInviteToken();
        return ResponseEntity.status(result.repeated() ? HttpStatus.OK : HttpStatus.CREATED)
            .body(new Created(result.tenantId(), result.slug(), result.url(), inviteLink, result.repeated()));
    }

    @PostMapping("/tenants/{id}/suspend")
    public TenantSummary suspend(@PathVariable long id, @RequestBody ReasonRequest request) {
        platform.suspend(id, request.reason());
        return TenantSummary.from(platform.get(id));
    }

    @PostMapping("/tenants/{id}/resume")
    public TenantSummary resume(@PathVariable long id) {
        platform.resume(id);
        return TenantSummary.from(platform.get(id));
    }

    @PostMapping("/tenants/{id}/delete")
    public TenantSummary delete(@PathVariable long id, @RequestBody ConfirmRequest request) {
        platform.delete(id, request.confirmName());
        return TenantSummary.from(platform.get(id));
    }

    @PostMapping("/tenants/{id}/restore")
    public TenantSummary restore(@PathVariable long id) {
        platform.restore(id);
        return TenantSummary.from(platform.get(id));
    }

    @PostMapping("/tenants/{id}/purge")
    public Map<String, Integer> purge(@PathVariable long id, @RequestBody ConfirmRequest request) {
        return platform.purge(id, request.confirmName());
    }

    /** A 30-minute support login as one of the company's users (default: an owner). */
    @PostMapping("/tenants/{id}/impersonate")
    public SupportLogin impersonate(@PathVariable long id, @RequestBody ImpersonateRequest request) {
        PlatformService.SupportLogin login = platform.impersonate(id, request.userId(), request.reason(), currentTenant.requireUser());
        User user = login.user();
        return new SupportLogin(login.token(), login.expiresAt(), login.url(), user.getId(),
            user.getFirstName() + " " + user.getLastName(), user.getEmail());
    }

    /** The platform's own log: companies created, suspended, deleted, purged; support logins. */
    @GetMapping("/audit")
    public List<AuditRow> platformAudit() {
        return com.erp.backend.tenancy.TenantScope.asSystem(() -> audit.latestPlatform(200)).stream().map(AuditRow::from).toList();
    }

    public record TenantSummary(Long id, String name, String businessId, String slug, String url, String status, String plan,
                                Instant trialEndsAt, Instant createdAt, String suspendedReason, Instant deletedAt,
                                Instant purgeAfter, boolean demo, String demoIndustry, Instant demoExpiresAt,
                                PlatformService.Usage usage) {
        static TenantSummary from(PlatformService.TenantRow row) {
            Tenant tenant = row.tenant();
            return new TenantSummary(tenant.getId(), tenant.getName(), tenant.getBusinessId(), tenant.getSubdomain(), row.url(),
                tenant.getStatus().name(), tenant.getPlan(), tenant.getTrialEndsAt(), tenant.getCreatedAt(), tenant.getSuspendedReason(),
                tenant.getDeletedAt(), tenant.getDeletedAt() == null ? null : tenant.getDeletedAt().plus(PlatformService.RESTORE_WINDOW),
                tenant.isDemo(), tenant.getDemoIndustry(), tenant.getDemoExpiresAt(), row.usage());
        }
    }

    public record TenantDetail(TenantSummary tenant, List<UserRow> users, List<AuditRow> audit) {
    }

    public record UserRow(Long id, String name, String email, String role, boolean active, Instant lastLoginAt) {
        static UserRow from(User user) {
            return new UserRow(user.getId(), user.getFirstName() + " " + user.getLastName(), user.getEmail(),
                user.getRole().name(), user.isActive(), user.getLastLoginAt());
        }
    }

    public record AuditRow(Instant at, String actor, boolean impersonated, String action, String details, Long tenantId) {
        static AuditRow from(AuditEntry entry) {
            return new AuditRow(entry.getCreatedAt(), entry.getActorEmail(), entry.getImpersonatorUserId() != null,
                entry.getAction(), entry.getDetails(), entry.getTenantId());
        }
    }

    public record NewTenant(String companyName, String businessId, String slug, String ownerFirstName, String ownerLastName,
                            String ownerEmail) {
    }

    public record Created(Long tenantId, String slug, String url, String inviteLink, boolean repeated) {
    }

    public record ReasonRequest(String reason) {
    }

    public record ConfirmRequest(String confirmName) {
    }

    public record ImpersonateRequest(Long userId, String reason) {
    }

    public record SupportLogin(String token, Instant expiresAt, String url, Long userId, String name, String email) {
    }
}
