package com.erp.backend.controllers;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.TenantDomain;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantAddresses;

/**
 * The company's address (<slug>.tehty.io) and its own domains. Owners only (/api/admin/**).
 */
@RestController
@RequestMapping("/api/admin")
public class AddressController {

    private final TenantAddresses addresses;
    private final TenantRepository tenants;
    private final CurrentTenant currentTenant;
    private final AuditService audit;

    public AddressController(TenantAddresses addresses, TenantRepository tenants, CurrentTenant currentTenant, AuditService audit) {
        this.addresses = addresses;
        this.tenants = tenants;
        this.currentTenant = currentTenant;
        this.audit = audit;
    }

    @GetMapping("/address")
    public Address address() {
        return address(tenantId());
    }

    /** Changes the address. The old one keeps working and redirects to the new one. */
    @PutMapping("/address")
    public Address changeSlug(@RequestBody SlugRequest request) {
        Tenant before = tenants.findById(tenantId()).orElseThrow();
        String previous = before.getSubdomain();
        Tenant tenant = addresses.changeSlug(before.getId(), request.slug());
        if (!previous.equals(tenant.getSubdomain())) {
            audit.record("company.slug_changed", "Tenant", tenant.getId(), previous + " → " + tenant.getSubdomain());
        }
        return address(tenant.getId());
    }

    @PostMapping("/domains")
    public ResponseEntity<Domain> addDomain(@RequestBody DomainRequest request) {
        TenantDomain domain = addresses.addCustomDomain(tenantId(), request.domain());
        audit.record("domain.added", "TenantDomain", domain.getId(), domain.getDomain());
        return ResponseEntity.status(HttpStatus.CREATED).body(domain(domain, currentSlug()));
    }

    @PostMapping("/domains/{id}/verify")
    public Domain verifyDomain(@PathVariable Long id) {
        TenantDomain domain = addresses.verifyCustomDomain(tenantId(), id);
        audit.record("domain.verified", "TenantDomain", domain.getId(), domain.getDomain());
        return domain(domain, currentSlug());
    }

    @DeleteMapping("/domains/{id}")
    public ResponseEntity<Void> removeDomain(@PathVariable Long id) {
        addresses.removeCustomDomain(tenantId(), id);
        audit.record("domain.removed", "TenantDomain", id, null);
        return ResponseEntity.noContent().build();
    }

    private Address address(Long tenantId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        List<Domain> domains = addresses.customDomains(tenantId).stream()
            .map(domain -> domain(domain, tenant.getSubdomain())).toList();
        return new Address(tenant.getSubdomain(), addresses.urlFor(tenant), addresses.baseDomain(), domains);
    }

    private Domain domain(TenantDomain domain, String slug) {
        String target = addresses.baseDomain().isEmpty() ? null : slug + "." + addresses.baseDomain();
        return new Domain(domain.getId(), domain.getDomain(), domain.getVerifiedAt() != null,
            TenantAddresses.TXT_PREFIX + domain.getDomain(), TenantAddresses.TXT_VALUE_PREFIX + domain.getVerificationToken(), target);
    }

    private String currentSlug() {
        return tenants.findById(tenantId()).orElseThrow().getSubdomain();
    }

    private Long tenantId() {
        return currentTenant.requireUser().getTenant().getId();
    }

    /** {@code url} is null when company subdomains are not in use (no APP_BASE_DOMAIN). */
    public record Address(String slug, String url, String baseDomain, List<Domain> domains) {
    }

    /** DNS records the company adds: a TXT record to prove ownership and a CNAME to point the domain here. */
    public record Domain(Long id, String domain, boolean verified, String txtName, String txtValue, String cnameTarget) {
    }

    public record SlugRequest(String slug) {
    }

    public record DomainRequest(String domain) {
    }
}
