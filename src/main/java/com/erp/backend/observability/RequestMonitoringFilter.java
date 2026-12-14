package com.erp.backend.observability;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Gives every request an id (X-Request-Id, also in every log line as requestId), times API calls,
 * counts them per company and records server errors. The company and user come from the
 * interceptor below, which runs once the login is known.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestMonitoringFilter extends OncePerRequestFilter {

    static final String TENANT = RequestMonitoringFilter.class.getName() + ".tenant";
    static final String API_KEY = RequestMonitoringFilter.class.getName() + ".apiKey";
    static final String RECORDED = RequestMonitoringFilter.class.getName() + ".recorded";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{8,40}");
    private static final Logger log = LoggerFactory.getLogger(RequestMonitoringFilter.class);

    private final Monitoring monitoring;

    public RequestMonitoringFilter(Monitoring monitoring) {
        this.monitoring = monitoring;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String given = request.getHeader("X-Request-Id");
        String requestId = given != null && SAFE_ID.matcher(given).matches() ? given : UUID.randomUUID().toString().substring(0, 13);
        MDC.put("requestId", requestId);
        response.setHeader("X-Request-Id", requestId);
        request.setAttribute("requestId", requestId);
        boolean api = request.getRequestURI().startsWith("/api/");
        long start = System.nanoTime();
        Throwable failure = null;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            failure = e;
            throw e;
        } finally {
            long millis = (System.nanoTime() - start) / 1_000_000;
            Long tenantId = (Long) request.getAttribute(TENANT);
            boolean error = failure != null || response.getStatus() >= 500;
            if (api) {
                monitoring.countRequest(tenantId, Boolean.TRUE.equals(request.getAttribute(API_KEY)), error, millis);
                if (failure != null && request.getAttribute(RECORDED) == null) {
                    monitoring.recordError(tenantId, failure, request.getMethod(), request.getRequestURI(), requestId);
                }
                if (millis >= Monitoring.SLOW_MILLIS) log.warn("Slow request {} {} took {} ms", request.getMethod(), request.getRequestURI(), millis);
            }
            MDC.remove("requestId");
            MDC.remove("tenantId");
            MDC.remove("userId");
        }
    }
}
