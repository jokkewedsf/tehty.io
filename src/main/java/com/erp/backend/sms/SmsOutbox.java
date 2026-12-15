package com.erp.backend.sms;

import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.erp.backend.entities.Tenant;
import com.erp.backend.settings.CompanySettingsService;
import com.erp.backend.tenancy.TenantScope;

/**
 * Text messages wait here and a background job sends them, retrying failures, like emails. A message
 * with a dedupe key already used is not queued again, so a reminder goes out once.
 */
@Service
public class SmsOutbox {

    static final int MAX_ATTEMPTS = 5;
    private static final Logger log = LoggerFactory.getLogger(SmsOutbox.class);

    private final JdbcTemplate jdbc;
    private final SmsProvider provider;
    private final CompanySettingsService settings;

    public SmsOutbox(JdbcTemplate jdbc, SmsProvider provider, CompanySettingsService settings) {
        this.jdbc = jdbc;
        this.provider = provider;
        this.settings = settings;
    }

    /** Queues a message; false when the key was used already. Throws when the number is not a mobile number. */
    public boolean queue(Tenant tenant, Long projectId, String dedupeKey, String phone, String body, String purpose) {
        String to = PhoneNumbers.toE164(phone);
        if (to == null || (to.startsWith("+358") && !PhoneNumbers.isFinnishMobile(to))) {
            throw new IllegalArgumentException("Puhelinnumero " + (phone == null ? "" : phone) + " ei ole matkapuhelinnumero.");
        }
        if (dedupeKey != null) {
            Integer used = jdbc.queryForObject("select count(*) from sms_outbox where dedupe_key = ?", Integer.class, dedupeKey);
            if (used != null && used > 0) return false;
        }
        String text = body.length() > 640 ? body.substring(0, 640) : body;
        Instant now = Instant.now();
        jdbc.update("insert into sms_outbox (tenant_id, project_id, dedupe_key, to_number, sender, body, purpose, status, attempts, next_attempt_at, created_at) "
            + "values (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?)", tenant.getId(), projectId, dedupeKey, to, sender(tenant), text, purpose, Timestamp.from(now), Timestamp.from(now));
        return true;
    }

    /** The company's own sender name, or its name in up to 11 plain letters. */
    String sender(Tenant tenant) {
        String own = settings.get(tenant.getId()).sms().sender();
        if (own != null && !own.isBlank()) return own;
        String plain = Normalizer.normalize(tenant.getName() == null ? "" : tenant.getName(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").replaceAll("(?i)\\b(oy|ab|ky|tmi|oyj)\\b", "").replaceAll("[^A-Za-z0-9]", "");
        if (plain.isEmpty()) plain = "Kentta";
        return plain.length() > 11 ? plain.substring(0, 11) : plain;
    }

    @Scheduled(fixedDelayString = "${app.sms.send-interval:PT15S}", initialDelayString = "${app.sms.send-interval:PT15S}")
    public int sendDue() {
        List<Map<String, Object>> due = TenantScope.asSystem(() -> jdbc.queryForList(
            "select id, to_number, sender, body, attempts from sms_outbox where status = 'PENDING' and next_attempt_at <= ? order by id limit 20",
            Timestamp.from(Instant.now())));
        int sent = 0;
        for (Map<String, Object> row : due) {
            long id = ((Number) value(row, "id")).longValue();
            int attempts = ((Number) value(row, "attempts")).intValue() + 1;
            try {
                String providerId = provider.send((String) value(row, "sender"), (String) value(row, "to_number"), (String) value(row, "body"));
                TenantScope.asSystem(() -> jdbc.update("update sms_outbox set status = 'SENT', attempts = ?, sent_at = ?, provider_id = ?, last_error = null where id = ?",
                    attempts, Timestamp.from(Instant.now()), providerId, id));
                sent++;
            } catch (Exception e) {
                String error = (e.getClass().getSimpleName() + ": " + e.getMessage());
                String cut = error.length() > 500 ? error.substring(0, 500) : error;
                boolean last = attempts >= MAX_ATTEMPTS;
                TenantScope.asSystem(() -> jdbc.update("update sms_outbox set status = ?, attempts = ?, last_error = ?, next_attempt_at = ? where id = ?",
                    last ? "FAILED" : "PENDING", attempts, cut, Timestamp.from(Instant.now().plus(Duration.ofMinutes(1L << (attempts - 1)))), id));
                log.warn("SMS {} {}: {}", id, last ? "failed for good" : "failed, retrying", cut);
            }
        }
        return sent;
    }

    private static Object value(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v != null ? v : row.get(key.toUpperCase());
    }
}
