package com.erp.backend.tenancy;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs before every other filter except API versioning:
 * <ul>
 *   <li>web requests start with no access to any company's rows ({@link TenantScope#NONE});
 *       TenantScopeFilter widens it once the user is known;</li>
 *   <li>the host name is resolved to a company ({@link HostMatch}, a request attribute);</li>
 *   <li>a page opened at a company's earlier slug is redirected to its current address;</li>
 *   <li>the API answers 404 at a subdomain no company uses.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestScopeFilter extends OncePerRequestFilter {

    private final TenantAddresses addresses;

    public RequestScopeFilter(TenantAddresses addresses) {
        this.addresses = addresses;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        TenantScope.set(TenantScope.NONE);
        try {
            HostMatch host = addresses.resolve(request.getServerName());
            request.setAttribute(HostMatch.REQUEST_ATTRIBUTE, host);
            String path = request.getRequestURI().substring(request.getContextPath().length());
            boolean api = path.startsWith("/api/");
            if (host.redirectUrl() != null && !api && "GET".equals(request.getMethod())) {
                String query = request.getQueryString();
                response.setStatus(HttpServletResponse.SC_MOVED_PERMANENTLY);
                response.setHeader("Location", host.redirectUrl() + path + (query == null ? "" : "?" + query));
                return;
            }
            if (host.kind() == HostMatch.Kind.UNKNOWN && api && !path.endsWith("/auth/tenant") && !path.endsWith("/auth/health")) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"Tässä osoitteessa ei ole yritystä\"}");
                return;
            }
            chain.doFilter(request, response);
        } finally {
            TenantScope.clear();
        }
    }
}
