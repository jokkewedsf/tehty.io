package com.erp.backend.tenancy;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.TenantDomain;
import com.erp.backend.repositories.TenantDomainRepository;
import com.erp.backend.repositories.TenantRepository;

/**
 * Company addresses: the slug ({@code <slug>.<base domain>}), earlier slugs kept as redirects, and
 * custom domains proven with a DNS TXT record. Also resolves a request's host name to a company.
 *
 * <p>Availability checks look across all companies on purpose (row-level security would otherwise
 * show a company only its own addresses).
 */
@Service
public class TenantAddresses {

    /** TXT record name and value prefix that prove a custom domain. */
    public static final String TXT_PREFIX = "_kentta.";
    public static final String TXT_VALUE_PREFIX = "kentta-verify=";

    private static final Pattern HOST_NAME = Pattern.compile(
        "^(?=.{4,253}$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$");
    private static final long CACHE_MILLIS = 60_000;

    private final TenantRepository tenants;
    private final TenantDomainRepository domains;
    private final DnsTxtLookup dns;
    private final String baseDomain;
    private final String appUrl;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public TenantAddresses(TenantRepository tenants, TenantDomainRepository domains, DnsTxtLookup dns,
                           @Value("${app.base-domain:}") String baseDomain,
                           @Value("${app.public-url:}") String appUrl) {
        this.appUrl = appUrl.trim().replaceAll("/+$", "");
        this.tenants = tenants;
        this.domains = domains;
        this.dns = dns;
        this.baseDomain = baseDomain.trim().toLowerCase(Locale.ROOT).replaceAll("^\\.|\\.$", "");
    }

    /** The service's domain, e.g. tehty.io; empty when company subdomains are not in use (development). */
    public String baseDomain() {
        return baseDomain;
    }

    /** The company's address, e.g. https://putki-lampo.tehty.io, or null without a base domain. */
    public String urlFor(Tenant tenant) {
        return baseDomain.isEmpty() ? null : "https://" + tenant.getSubdomain() + "." + baseDomain;
    }

    /**
     * Where links sent to people point (invites, customer approvals): the company's own address,
     * else APP_PUBLIC_URL, else the address this request came to.
     */
    public String linkBase(Tenant tenant) {
        String url = urlFor(tenant);
        if (url != null) return url;
        if (!appUrl.isEmpty()) return appUrl;
        return org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    /** A free slug for a new company's name: the name's slug, or with -2, -3... if taken. */
    public String freeSlugFor(String companyName) {
        String base = CompanySlugs.fromName(companyName);
        String candidate = base;
        for (int n = 2; taken(candidate, null); n++) {
            String suffix = "-" + n;
            candidate = (base.length() + suffix.length() > CompanySlugs.MAX_LENGTH
                ? base.substring(0, CompanySlugs.MAX_LENGTH - suffix.length()).replaceAll("-+$", "") : base) + suffix;
        }
        return candidate;
    }

    /** Whether another company uses the slug, now or as an earlier address. */
    public boolean taken(String slug, Long exceptTenantId) {
        return TenantScope.asSystem(() -> tenants.findBySubdomain(slug)
                .map(tenant -> !tenant.getId().equals(exceptTenantId)).orElse(false)
            || domains.findByDomain(slug)
                .map(domain -> !domain.getTenant().getId().equals(exceptTenantId)).orElse(false));
    }

    /** Changes the company's slug. The old one keeps working as a redirect. */
    @Transactional
    public Tenant changeSlug(Long tenantId, String typed) {
        String slug = CompanySlugs.normalize(typed);
        String problem = CompanySlugs.problem(slug);
        if (problem != null) throw new IllegalArgumentException(problem);
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        if (slug.equals(tenant.getSubdomain())) return tenant;
        if (taken(slug, tenantId)) throw new IllegalStateException("Osoite on jo toisen yrityksen käytössä");
        // Taking back one of the company's own earlier slugs removes it from the redirects.
        domains.findByDomain(slug).ifPresent(domains::delete);
        domains.flush();
        TenantDomain alias = new TenantDomain();
        alias.setTenant(tenant);
        alias.setKind(TenantDomain.Kind.ALIAS);
        alias.setDomain(tenant.getSubdomain());
        alias.setVerifiedAt(Instant.now());
        alias.setCreatedAt(Instant.now());
        domains.save(alias);
        tenant.setSubdomain(slug);
        cache.clear();
        return tenants.save(tenant);
    }

    @Transactional(readOnly = true)
    public List<TenantDomain> customDomains(Long tenantId) {
        return domains.findByTenantIdAndKindOrderByCreatedAt(tenantId, TenantDomain.Kind.CUSTOM);
    }

    /** Adds a custom domain, unverified until its TXT record is found. */
    @Transactional
    public TenantDomain addCustomDomain(Long tenantId, String typed) {
        String domain = typed == null ? "" : typed.trim().toLowerCase(Locale.ROOT)
            .replaceFirst("^https?://", "").replaceFirst("[/?#].*$", "").replaceFirst("\\.$", "");
        if (!HOST_NAME.matcher(domain).matches()) throw new IllegalArgumentException("Kirjoita verkkotunnus, esim. app.yritys.fi");
        if (!baseDomain.isEmpty() && (domain.equals(baseDomain) || domain.endsWith("." + baseDomain))) {
            throw new IllegalArgumentException("Palvelun omia osoitteita ei voi lisätä omaksi verkkotunnukseksi");
        }
        if (TenantScope.asSystem(() -> domains.existsByDomain(domain))) {
            throw new IllegalStateException("Verkkotunnus on jo lisätty");
        }
        TenantDomain custom = new TenantDomain();
        custom.setTenant(tenants.findById(tenantId).orElseThrow());
        custom.setKind(TenantDomain.Kind.CUSTOM);
        custom.setDomain(domain);
        byte[] token = new byte[16];
        random.nextBytes(token);
        custom.setVerificationToken(HexFormat.of().formatHex(token));
        custom.setCreatedAt(Instant.now());
        return domains.save(custom);
    }

    /** Marks a custom domain verified once its TXT record holds the token. */
    @Transactional
    public TenantDomain verifyCustomDomain(Long tenantId, Long domainId) {
        TenantDomain custom = customDomain(tenantId, domainId);
        if (custom.getVerifiedAt() != null) return custom;
        String expected = TXT_VALUE_PREFIX + custom.getVerificationToken();
        if (!dns.txt(TXT_PREFIX + custom.getDomain()).contains(expected)) {
            throw new IllegalStateException("TXT-tietuetta ei löytynyt vielä. DNS-muutokset voivat näkyä vasta tunnin kuluttua.");
        }
        custom.setVerifiedAt(Instant.now());
        cache.clear();
        return custom;
    }

    @Transactional
    public void removeCustomDomain(Long tenantId, Long domainId) {
        domains.delete(customDomain(tenantId, domainId));
        cache.clear();
    }

    private TenantDomain customDomain(Long tenantId, Long domainId) {
        return domains.findByIdAndTenantId(domainId, tenantId)
            .filter(domain -> domain.getKind() == TenantDomain.Kind.CUSTOM)
            .orElseThrow(() -> new IllegalArgumentException("Verkkotunnusta ei löydy"));
    }

    /** Forgets cached host names, after a company's status or address changes. */
    public void forgetCachedHosts() {
        cache.clear();
    }

    /** Which company a host name belongs to. Cached for a minute; changes here clear the cache. */
    public HostMatch resolve(String host) {
        if (baseDomain.isEmpty() || host == null || host.isBlank()) return HostMatch.ROOT;
        String name = host.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "").replaceFirst("\\.$", "");
        Cached cached = cache.get(name);
        if (cached != null && cached.expires > System.currentTimeMillis()) return cached.match;
        HostMatch match = TenantScope.asSystem(() -> lookUp(name));
        if (cache.size() > 10_000) cache.clear();
        cache.put(name, new Cached(match, System.currentTimeMillis() + CACHE_MILLIS));
        return match;
    }

    private HostMatch lookUp(String name) {
        if (name.equals(baseDomain) || name.equals("www." + baseDomain) || name.equals("app." + baseDomain)) {
            return HostMatch.ROOT;
        }
        if (name.endsWith("." + baseDomain)) {
            String slug = name.substring(0, name.length() - baseDomain.length() - 1);
            if (slug.contains(".")) return HostMatch.UNKNOWN;
            var current = tenants.findBySubdomain(slug);
            if (current.isPresent()) {
                // A deleted company's address no longer belongs to anyone.
                return current.get().getStatus() == Tenant.Status.DELETED ? HostMatch.UNKNOWN : match(current.get(), null);
            }
            return domains.findByDomain(slug)
                .filter(domain -> domain.getKind() == TenantDomain.Kind.ALIAS)
                .filter(alias -> alias.getTenant().getStatus() != Tenant.Status.DELETED)
                .map(alias -> match(alias.getTenant(), urlFor(alias.getTenant())))
                .orElse(HostMatch.UNKNOWN);
        }
        return domains.findByDomain(name)
            .filter(domain -> domain.getKind() == TenantDomain.Kind.CUSTOM && domain.getVerifiedAt() != null)
            .filter(custom -> custom.getTenant().getStatus() != Tenant.Status.DELETED)
            .map(custom -> match(custom.getTenant(), null))
            // Hosts we do not know (the server's own address, localhost) act as the service's root.
            .orElse(HostMatch.ROOT);
    }

    private static HostMatch match(Tenant tenant, String redirectUrl) {
        return new HostMatch(HostMatch.Kind.TENANT, tenant.getId(), tenant.getName(), tenant.getSubdomain(), redirectUrl);
    }

    private record Cached(HostMatch match, long expires) {
    }
}
