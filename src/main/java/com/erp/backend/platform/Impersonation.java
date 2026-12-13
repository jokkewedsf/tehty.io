package com.erp.backend.platform;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Attached to the authentication of a support login (a platform admin acting as a company's user).
 * The audit log records the admin on every entry made with it.
 */
public record Impersonation(Long adminUserId, String adminEmail) {

    /** The support login behind the current request, or null. */
    public static Impersonation current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getDetails() instanceof Impersonation impersonation ? impersonation : null;
    }
}
