package com.erp.backend.observability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLongArray;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.erp.backend.tenancy.TenantScope;

/**
 * Per-company usage and server errors. Requests are counted in memory and written once a minute,
 * so counting costs nothing per request. Errors are grouped by cause (exception and where it was
 * thrown): the same bug in one company is one row with a count, not thousands of rows.
 */
@Service
public class Monitoring {

    private static final Logger log = LoggerFactory.getLogger(Monitoring.class);
    static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");
    static final long SLOW_MILLIS = 2000;

    private record Key(long tenantId, LocalDate day) {
    }

    /** requests, api, errors, slow, millis */
    private final Map<Key, AtomicLongArray> pending = new ConcurrentHashMap<>();
    private final JdbcTemplate jdbc;

    public Monitoring(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void countRequest(Long tenantId, boolean viaApiKey, boolean error, long millis) {
        if (tenantId == null) return;
        AtomicLongArray c = pending.computeIfAbsent(new Key(tenantId, LocalDate.now(ZONE)), (k) -> new AtomicLongArray(5));
        c.incrementAndGet(0);
        if (viaApiKey) c.incrementAndGet(1);
        if (error) c.incrementAndGet(2);
        if (millis >= SLOW_MILLIS) c.incrementAndGet(3);
        c.addAndGet(4, millis);
    }

    @Scheduled(fixedDelayString = "${app.monitoring.flush-interval:PT1M}", initialDelayString = "${app.monitoring.flush-interval:PT1M}")
    public void flush() {
        for (Key key : List.copyOf(pending.keySet())) {
            AtomicLongArray c = pending.remove(key);
            if (c == null) continue;
            try {
                TenantScope.asSystem(() -> {
                    int updated = jdbc.update("update tenant_usage_daily set requests = requests + ?, api_requests = api_requests + ?, errors = errors + ?, "
                        + "slow_requests = slow_requests + ?, total_millis = total_millis + ? where tenant_id = ? and usage_date = ?",
                        c.get(0), c.get(1), c.get(2), c.get(3), c.get(4), key.tenantId(), key.day());
                    if (updated == 0) {
                        jdbc.update("insert into tenant_usage_daily (tenant_id, usage_date, requests, api_requests, errors, slow_requests, total_millis) values (?, ?, ?, ?, ?, ?, ?)",
                            key.tenantId(), key.day(), c.get(0), c.get(1), c.get(2), c.get(3), c.get(4));
                    }
                    return null;
                });
            } catch (RuntimeException e) {
                // A deleted company's counts are dropped; anything else is logged and the counts are lost.
                log.warn("Usage counts for company {} not saved: {}", key.tenantId(), e.getMessage());
            }
        }
    }

    /** Keeps the tables small: usage for 13 months, fixed errors for 90 days. */
    @Scheduled(cron = "${app.monitoring.cleanup-cron:0 45 3 * * *}")
    public void cleanUp() {
        TenantScope.asSystem(() -> {
            jdbc.update("delete from tenant_usage_daily where usage_date < ?", LocalDate.now(ZONE).minusDays(400));
            jdbc.update("delete from error_events where resolved = true and last_seen < ?", Timestamp.from(Instant.now().minus(java.time.Duration.ofDays(90))));
            return null;
        });
    }

    /** Records a server error, grouped with earlier ones of the same cause in the same company. */
    public void recordError(Long tenantId, Throwable error, String method, String path, String requestId) {
        try {
            Throwable root = error;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            String exception = root.getClass().getName();
            String location = location(root);
            String fingerprint = sha256(exception + "|" + location);
            String message = trim(root.getMessage(), 1000);
            Instant now = Instant.now();
            TenantScope.asSystem(() -> {
                int updated = jdbc.update("update error_events set occurrences = occurrences + 1, last_seen = ?, message = ?, method = ?, path = ?, request_id = ?, resolved = false "
                    + "where fingerprint = ? and " + (tenantId == null ? "tenant_id is null" : "tenant_id = " + tenantId.longValue()),
                    Timestamp.from(now), message, method, trim(path, 300), requestId, fingerprint);
                if (updated == 0) {
                    jdbc.update("insert into error_events (tenant_id, fingerprint, exception, message, location, method, path, request_id, occurrences, first_seen, last_seen, resolved) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, false)",
                        tenantId, fingerprint, trim(exception, 200), message, location, method, trim(path, 300), requestId, Timestamp.from(now), Timestamp.from(now));
                }
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Error event not saved: {}", e.getMessage());
        }
    }

    /** The first stack frame in Kenttä's own code, else the top frame. */
    static String location(Throwable error) {
        StackTraceElement[] stack = error.getStackTrace();
        for (StackTraceElement frame : stack) {
            if (frame.getClassName().startsWith("com.erp.")) return trim(frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber(), 300);
        }
        return stack.length == 0 ? "" : trim(stack[0].toString(), 300);
    }

    private static String trim(String text, int max) {
        if (text == null) return null;
        return text.length() <= max ? text : text.substring(0, max);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
