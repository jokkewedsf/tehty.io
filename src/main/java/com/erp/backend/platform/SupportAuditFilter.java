package com.erp.backend.platform;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.erp.backend.services.AuditService;

/**
 * Records every change made with a support login (any request other than GET) in the company's
 * audit log, with the platform admin behind it: what was called and how it ended. Runs inside the
 * security chain's context (ordered after it), where the login and the company are known.
 */
@Component
@Order(0)
public class SupportAuditFilter extends OncePerRequestFilter {

    private final AuditService audit;

    public SupportAuditFilter(AuditService audit) {
        this.audit = audit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } finally {
            String method = request.getMethod();
            if (Impersonation.current() != null && !"GET".equals(method) && !"HEAD".equals(method) && !"OPTIONS".equals(method)) {
                audit.record("support.request", null, null, method + " " + request.getRequestURI() + " → " + response.getStatus());
            }
        }
    }
}
