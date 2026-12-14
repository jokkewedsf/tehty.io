package com.erp.backend.observability;

import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.erp.backend.entities.User;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Puts the logged-in company and user on the request (for counting) and in the log context; records unhandled errors with them. */
@Component
public class MonitoringInterceptor implements HandlerInterceptor {

    private final Monitoring monitoring;

    public MonitoringInterceptor(Monitoring monitoring) {
        this.monitoring = monitoring;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user && user.getTenant() != null) {
            request.setAttribute(RequestMonitoringFilter.TENANT, user.getTenant().getId());
            request.setAttribute(RequestMonitoringFilter.API_KEY, user.isViaApiKey());
            MDC.put("tenantId", String.valueOf(user.getTenant().getId()));
            MDC.put("userId", String.valueOf(user.getId()));
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (ex != null && request.getRequestURI().startsWith("/api/")) {
            monitoring.recordError((Long) request.getAttribute(RequestMonitoringFilter.TENANT), ex, request.getMethod(), request.getRequestURI(),
                (String) request.getAttribute("requestId"));
            request.setAttribute(RequestMonitoringFilter.RECORDED, true);
        }
    }
}
