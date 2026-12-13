package com.erp.backend.tenancy;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.erp.backend.entities.User;

/**
 * Sets the request's {@link TenantScope} once authentication is known (runs in the security chain,
 * after the bearer token filter):
 * <ul>
 *   <li>a logged-in user: their company;</li>
 *   <li>the public endpoints that look records up across companies by email or token (login, sign-up,
 *       invites, customer portal): system;</li>
 *   <li>anything else: no rows.</li>
 * </ul>
 * The scope is cleared when the request ends.
 */
public class TenantScopeFilter extends OncePerRequestFilter {

    /** Keep in step with the public endpoints in SecurityConfig. Paths are after ApiVersionFilter. */
    static final List<String> SYSTEM_PATHS = List.of(
        "/api/auth/login", "/api/auth/signup", "/api/auth/demo", "/api/auth/invites/", "/api/portal/",
        "/api/calendar/ics/", "/api/calendar/oauth/");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (belongsToAnotherCompany(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"message\":\"Tunnus kuuluu toiseen yritykseen. Kirjaudu oman yrityksesi osoitteessa.\"}");
            return;
        }
        TenantScope.set(scopeFor(request));
        try {
            chain.doFilter(request, response);
        } finally {
            TenantScope.clear();
        }
    }

    /** A login of one company used at another company's address (platform pages are at the main address only). */
    private static boolean belongsToAnotherCompany(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith("/api/platform/") && request.getAttribute(HostMatch.REQUEST_ATTRIBUTE) instanceof HostMatch host && host.isTenant()) {
            return true;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof User user
            && request.getAttribute(HostMatch.REQUEST_ATTRIBUTE) instanceof HostMatch host && host.isTenant()
            && !host.tenantId().equals(user.getTenant().getId());
    }

    private static TenantScope scopeFor(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (authentication != null && authentication.getPrincipal() instanceof User user) {
            // Platform administration works across companies; SecurityConfig lets only platform admins in.
            if (path.startsWith("/api/platform/")) return TenantScope.SYSTEM;
            return TenantScope.tenant(user.getTenant().getId());
        }
        for (String prefix : SYSTEM_PATHS) {
            if (path.equals(prefix) || (prefix.endsWith("/") && path.startsWith(prefix))) return TenantScope.SYSTEM;
        }
        return TenantScope.NONE;
    }
}
