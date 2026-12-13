package com.erp.backend.tenancy;

/**
 * What a request's host name says about the company:
 * ROOT is the service's own address (sign-up and any company's login), TENANT a company's address,
 * UNKNOWN a subdomain no company uses. {@code redirectUrl} is set for an earlier slug.
 */
public record HostMatch(Kind kind, Long tenantId, String tenantName, String slug, String redirectUrl) {

    public enum Kind { ROOT, TENANT, UNKNOWN }

    public static final String REQUEST_ATTRIBUTE = HostMatch.class.getName();
    public static final HostMatch ROOT = new HostMatch(Kind.ROOT, null, null, null, null);
    public static final HostMatch UNKNOWN = new HostMatch(Kind.UNKNOWN, null, null, null, null);

    public boolean isTenant() {
        return kind == Kind.TENANT;
    }
}
