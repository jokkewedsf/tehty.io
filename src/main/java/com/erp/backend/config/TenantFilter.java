package com.erp.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TenantFilter extends OncePerRequestFilter {

    @Autowired(required = false)
    private HibernateFilterService hibernateFilterService;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String tenantValue = extractTenantValue(request);
        if (tenantValue != null && !tenantValue.isBlank()) {
            TenantContext.setCurrentTenantId(tenantValue.trim());
            response.setHeader("X-Tenant-Id", tenantValue.trim());

            // Enable Hibernate filter for automatic tenant filtering
            if (hibernateFilterService != null) {
                hibernateFilterService.enableTenantFilter();
            }
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private String extractTenantValue(HttpServletRequest request) {
        String header = request.getHeader("X-Tenant-Id");
        if (header != null && !header.isBlank()) {
            return header;
        }

        String legacy = request.getHeader("X-Tenant");
        if (legacy != null && !legacy.isBlank()) {
            return legacy;
        }

        String host = request.getHeader("Host");
        if (host != null && !host.isBlank()) {
            String hostName = host.split(":")[0].trim();
            if (hostName != null && !hostName.isBlank() && !"localhost".equalsIgnoreCase(hostName) && !"127.0.0.1".equals(hostName) && !"0.0.0.0".equals(hostName)) {
                String[] parts = hostName.split("\\.");
                if (parts.length > 1) {
                    return parts[0];
                }
            }
        }

        return null;
    }
}
