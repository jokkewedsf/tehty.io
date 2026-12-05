package com.erp.backend.config;

import com.erp.backend.entities.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class TenantBindingFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof User user) || user.getTenant() == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String actual = String.valueOf(user.getTenant().getId());
        String header = request.getHeader("X-Tenant-Id");
        if (header != null && !header.isBlank() && !header.trim().equals(actual)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"Tenant ei vastaa kirjautunutta käyttäjää\"}");
            return;
        }

        TenantContext.setCurrentTenantId(actual);
        filterChain.doFilter(new HeaderOverrideRequest(request, actual), response);
    }

    private static final class HeaderOverrideRequest extends HttpServletRequestWrapper {
        private final String tenantId;

        private HeaderOverrideRequest(HttpServletRequest request, String tenantId) {
            super(request);
            this.tenantId = tenantId;
        }

        @Override
        public String getHeader(String name) {
            if ("X-Tenant-Id".equalsIgnoreCase(name)) {
                return tenantId;
            }
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if ("X-Tenant-Id".equalsIgnoreCase(name)) {
                return Collections.enumeration(Collections.singletonList(tenantId));
            }
            return super.getHeaders(name);
        }
    }
}
