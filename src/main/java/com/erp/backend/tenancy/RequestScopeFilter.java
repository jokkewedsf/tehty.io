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
 * Web requests start with no access to any company's rows ({@link TenantScope#NONE}) before any
 * other filter runs; TenantScopeFilter widens it once the user is known.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestScopeFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        TenantScope.set(TenantScope.NONE);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantScope.clear();
        }
    }
}
