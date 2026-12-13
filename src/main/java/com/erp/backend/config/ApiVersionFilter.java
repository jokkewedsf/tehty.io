package com.erp.backend.config;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The public API is versioned: {@code /api/v1/...}. Version 1 is served by the same handlers as the
 * original unversioned {@code /api/...} paths, which stay as an alias so links and clients made before
 * versioning keep working. This filter runs before Spring Security, so security rules and controllers
 * see one path whichever form the client used.
 *
 * <p>When a version 2 is needed, map its handlers under {@code /api/v2} and stop rewriting them here.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiVersionFilter extends OncePerRequestFilter {

    static final String V1 = "/api/v1/";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!path.startsWith(V1)) {
            chain.doFilter(request, response);
            return;
        }
        String rewritten = "/api/" + path.substring(V1.length());
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override
            public String getRequestURI() {
                return request.getContextPath() + rewritten;
            }

            @Override
            public StringBuffer getRequestURL() {
                StringBuffer url = new StringBuffer(request.getRequestURL());
                int at = url.indexOf(V1);
                return at < 0 ? url : url.replace(at, at + V1.length(), "/api/");
            }

            @Override
            public String getServletPath() {
                return rewritten;
            }

            @Override
            public String getPathInfo() {
                return null;
            }
        }, response);
    }
}
