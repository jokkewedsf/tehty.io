package com.erp.backend.config;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits API requests per client address in fixed windows: logins and sign-ups tightly (guessing
 * passwords, creating companies in bulk), public links moderately, the rest of the API generously.
 * Answers 429 with Retry-After. Counters live in this server's memory, so with several server
 * instances each counts on its own. On in production (app.rate-limit.enabled).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class RateLimitFilter extends OncePerRequestFilter {

    private record Rule(String name, int limit, Duration window) {
    }

    private final boolean enabled;
    private final Rule login;
    private final Rule signup;
    private final Rule publicLinks;
    private final Rule api;
    private final Map<String, AtomicInteger> counters = new ConcurrentHashMap<>();
    private volatile long lastCleanup = System.currentTimeMillis();

    public RateLimitFilter(@Value("${app.rate-limit.enabled:false}") boolean enabled,
                           @Value("${app.rate-limit.login-per-minute:10}") int loginPerMinute,
                           @Value("${app.rate-limit.signup-per-hour:5}") int signupPerHour,
                           @Value("${app.rate-limit.public-per-minute:60}") int publicPerMinute,
                           @Value("${app.rate-limit.api-per-minute:600}") int apiPerMinute) {
        this.enabled = enabled;
        this.login = new Rule("login", loginPerMinute, Duration.ofMinutes(1));
        this.signup = new Rule("signup", signupPerHour, Duration.ofHours(1));
        this.publicLinks = new Rule("public", publicPerMinute, Duration.ofMinutes(1));
        this.api = new Rule("api", apiPerMinute, Duration.ofMinutes(1));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Rule rule = enabled ? ruleFor(request) : null;
        if (rule != null) {
            long now = System.currentTimeMillis();
            long windowMillis = rule.window().toMillis();
            long window = now / windowMillis;
            String key = rule.name() + "|" + request.getRemoteAddr() + "|" + window;
            int count = counters.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
            cleanup(now);
            if (count > rule.limit()) {
                long retryAfter = Math.max(1, ((window + 1) * windowMillis - now) / 1000);
                response.setStatus(429);
                response.setHeader("Retry-After", String.valueOf(retryAfter));
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"Liian monta pyyntöä. Yritä hetken kuluttua uudelleen.\"}");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private Rule ruleFor(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length()).replaceFirst("^/api/v1/", "/api/");
        if (!path.startsWith("/api/") || path.equals("/api/auth/health")) return null;
        boolean post = "POST".equals(request.getMethod());
        if (post && path.equals("/api/auth/login")) return login;
        if (post && path.equals("/api/auth/signup")) return signup;
        if (path.startsWith("/api/portal/") || path.startsWith("/api/auth/invites/") || path.equals("/api/auth/tenant")) return publicLinks;
        return api;
    }

    /** Drops counters of past windows, at most once a minute. */
    private void cleanup(long now) {
        if (now - lastCleanup < 60_000) return;
        lastCleanup = now;
        counters.keySet().removeIf(key -> {
            String[] parts = key.split("\\|");
            long window = Long.parseLong(parts[2]);
            long windowMillis = switch (parts[0]) {
                case "signup" -> Duration.ofHours(1).toMillis();
                default -> Duration.ofMinutes(1).toMillis();
            };
            return window < now / windowMillis;
        });
    }
}
