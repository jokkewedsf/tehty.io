package com.erp.backend.email;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.entities.OutboxEmail;
import com.erp.backend.repositories.OutboxEmailRepository;

/**
 * Emails are queued in the same transaction as the change that causes them, so an email goes out
 * only if the change is saved, and a failed send never undoes the change. A background job sends
 * due emails and retries failures with a growing delay, up to {@value #MAX_ATTEMPTS} attempts.
 */
@Service
public class EmailOutbox {

    static final int MAX_ATTEMPTS = 6;
    private static final Logger log = LoggerFactory.getLogger(EmailOutbox.class);

    private final OutboxEmailRepository emails;
    private final EmailSender sender;

    public EmailOutbox(OutboxEmailRepository emails, EmailSender sender) {
        this.emails = emails;
        this.sender = sender;
    }

    /** Queues an email. A repeated dedupe key is ignored, so retried work does not send twice. */
    @Transactional
    public void queue(Long tenantId, String dedupeKey, String recipient, String subject, String body) {
        if (dedupeKey != null && emails.existsByDedupeKey(dedupeKey)) return;
        // .invalid can never be delivered (RFC 2606); demo companies' people use it.
        if (recipient == null || recipient.toLowerCase(java.util.Locale.ROOT).endsWith(".invalid")) return;
        OutboxEmail email = new OutboxEmail();
        Instant now = Instant.now();
        email.setTenantId(tenantId);
        email.setDedupeKey(dedupeKey);
        email.setRecipient(recipient);
        email.setSubject(subject);
        email.setBody(body);
        email.setStatus(OutboxEmail.Status.PENDING);
        email.setNextAttemptAt(now);
        email.setCreatedAt(now);
        emails.save(email);
    }

    /** Sends what is due. Runs every 15 seconds; across companies, as background jobs do. */
    @Scheduled(fixedDelayString = "${app.email.send-interval:PT15S}", initialDelayString = "${app.email.send-interval:PT15S}")
    @Transactional
    public int sendDue() {
        List<OutboxEmail> due = emails.findByStatusAndNextAttemptAtLessThanEqualOrderById(
            OutboxEmail.Status.PENDING, Instant.now(), PageRequest.of(0, 20));
        for (OutboxEmail email : due) {
            email.setAttempts(email.getAttempts() + 1);
            try {
                sender.send(email.getRecipient(), email.getSubject(), email.getBody());
                email.setStatus(OutboxEmail.Status.SENT);
                email.setSentAt(Instant.now());
                email.setLastError(null);
            } catch (Exception e) {
                String error = e.getClass().getSimpleName() + ": " + e.getMessage();
                email.setLastError(error.length() > 2000 ? error.substring(0, 2000) : error);
                if (email.getAttempts() >= MAX_ATTEMPTS) {
                    email.setStatus(OutboxEmail.Status.FAILED);
                    log.error("Email {} to {} failed for good: {}", email.getId(), email.getRecipient(), error);
                } else {
                    // 1, 2, 4, 8, 16 minutes.
                    email.setNextAttemptAt(Instant.now().plus(Duration.ofMinutes(1L << (email.getAttempts() - 1))));
                    log.warn("Email {} to {} failed, retrying: {}", email.getId(), email.getRecipient(), error);
                }
            }
        }
        return due.size();
    }
}
