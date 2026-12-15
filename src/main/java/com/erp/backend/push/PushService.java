package com.erp.backend.push;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.tenancy.TenantScope;

/**
 * Push notifications to the native apps. Phones register their token after login; a notification is
 * sent after the change that causes it is saved, on a background thread, so a slow push service never
 * slows the request. Tokens the push service reports as gone are removed.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);

    private final JdbcTemplate jdbc;
    private final PushProviders providers;
    private final ExecutorService executor = Executors.newFixedThreadPool(2, (r) -> {
        Thread t = new Thread(r, "push");
        t.setDaemon(true);
        return t;
    });

    public PushService(JdbcTemplate jdbc, PushProviders providers) {
        this.jdbc = jdbc;
        this.providers = providers;
    }

    public void register(User user, String platform, String token) {
        if (user.isViaApiKey()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Laitteen rekisteröi sovellus.");
        if (!"ios".equals(platform) && !"android".equals(platform)) throw new IllegalArgumentException("Alusta on ios tai android.");
        if (token == null || token.isBlank() || token.length() > 400) throw new IllegalArgumentException("Laitteen tunniste puuttuu.");
        Timestamp now = Timestamp.from(Instant.now());
        TenantScope.asSystem(() -> {
            // A phone that changes hands (or companies) belongs to whoever registered it last.
            jdbc.update("delete from device_tokens where token = ?", token);
            return jdbc.update("insert into device_tokens (tenant_id, user_id, platform, token, created_at, last_seen_at) values (?, ?, ?, ?, ?, ?)",
                user.getTenant().getId(), user.getId(), platform, token, now, now);
        });
    }

    public void unregister(User user, String token) {
        TenantScope.asSystem(() -> jdbc.update("delete from device_tokens where token = ? and user_id = ?", token, user.getId()));
    }

    /** Sends to every phone of these people once the current transaction commits (or now, without one). */
    public void notify(Long tenantId, List<Long> userIds, String title, String body, Map<String, String> data) {
        if (userIds == null || userIds.isEmpty()) return;
        Runnable send = () -> executor.submit(() -> deliver(tenantId, userIds, title, body, data));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /** The company's owners and office staff. */
    public List<Long> office(Long tenantId) {
        return TenantScope.asSystem(() -> jdbc.queryForList("select id from users where tenant_id = ? and active = true and role in ('OWNER', 'OFFICE')",
            Long.class, tenantId));
    }

    void deliver(Long tenantId, List<Long> userIds, String title, String body, Map<String, String> data) {
        try {
            String in = String.join(",", userIds.stream().map(String::valueOf).toList());
            List<Map<String, Object>> devices = TenantScope.asSystem(() -> jdbc.queryForList(
                "select id, platform, token from device_tokens where tenant_id = ? and user_id in (" + in + ")", tenantId));
            for (Map<String, Object> d : devices) {
                String platform = (String) value(d, "platform");
                String token = (String) value(d, "token");
                try {
                    if (providers.forPlatform(platform).send(token, title, body, data) == PushProvider.Outcome.INVALID_TOKEN) {
                        TenantScope.asSystem(() -> jdbc.update("delete from device_tokens where token = ?", token));
                    }
                } catch (Exception e) {
                    log.warn("Push to a {} device failed: {}", platform, e.getMessage());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Push not sent: {}", e.getMessage());
        }
    }

    private static Object value(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v != null ? v : row.get(key.toUpperCase());
    }
}
