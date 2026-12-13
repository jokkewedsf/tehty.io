package com.erp.backend.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.erp.backend.entities.User;
import com.erp.backend.tenancy.TenantScope;

/**
 * Makes a write safe to send twice. A logged-in POST, PUT, PATCH or DELETE that carries an
 * {@code Idempotency-Key} header is done once; sending the same key again (a phone resending its
 * offline queue after a lost answer, a double tap) returns the first answer without repeating the
 * write. Keys are per company and kept for two days. Answers of server errors (5xx) are not kept, so
 * those can be retried. Runs inside the security chain's context (ordered after it).
 */
@Component
@Order(1)
public class IdempotencyFilter extends OncePerRequestFilter {

    static final String HEADER = "Idempotency-Key";
    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final int MAX_STORED_BODY = 512 * 1024;

    private final JdbcTemplate jdbc;

    public IdempotencyFilter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record Stored(String method, String path, int status, String contentType, String body) {
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        Long tenantId = tenantId();
        String path = request.getRequestURI();
        // Sign-up has its own idempotency (provisioning); only logged-in API writes are handled here.
        if (key == null || key.isBlank() || tenantId == null || !WRITES.contains(request.getMethod()) || !path.contains("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        if (key.length() > 100) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Idempotency-Key is too long");
            return;
        }
        List<Stored> previous = jdbc.query(
            "select method, path, status, content_type, body from idempotent_requests where tenant_id = ? and idempotency_key = ?",
            (row, n) -> new Stored(row.getString(1), row.getString(2), row.getInt(3), row.getString(4), row.getString(5)),
            tenantId, key);
        if (!previous.isEmpty()) {
            Stored stored = previous.get(0);
            if (!stored.method().equals(request.getMethod()) || !stored.path().equals(path)) {
                response.setStatus(422);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"Sama Idempotency-Key on jo käytetty toiseen pyyntöön\"}");
                return;
            }
            response.setStatus(stored.status());
            response.setHeader("Idempotent-Replay", "true");
            if (stored.contentType() != null) response.setContentType(stored.contentType());
            if (stored.body() != null) response.getOutputStream().write(stored.body().getBytes(StandardCharsets.UTF_8));
            return;
        }

        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, wrapper);
        } finally {
            int status = wrapper.getStatus();
            if (status < 500) {
                byte[] body = wrapper.getContentAsByteArray();
                try {
                    jdbc.update("insert into idempotent_requests (tenant_id, idempotency_key, method, path, status, content_type, body, created_at)"
                            + " values (?, ?, ?, ?, ?, ?, ?, ?)",
                        tenantId, key, request.getMethod(), path, status, wrapper.getContentType(),
                        body.length <= MAX_STORED_BODY ? new String(body, StandardCharsets.UTF_8) : null, Timestamp.from(Instant.now()));
                } catch (DataIntegrityViolationException sameKeyAtTheSameTime) {
                    // Another copy of the same request finished first; its answer is the one kept.
                }
            }
            wrapper.copyBodyToResponse();
        }
    }

    /** Forgets keys after two days. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public int forgetOldKeys() {
        return TenantScope.asSystem(() -> jdbc.update("delete from idempotent_requests where created_at < ?",
            Timestamp.from(Instant.now().minus(Duration.ofDays(2)))));
    }

    private static Long tenantId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof User user ? user.getTenant().getId() : null;
    }
}
