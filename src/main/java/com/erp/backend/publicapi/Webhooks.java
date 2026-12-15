package com.erp.backend.publicapi;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.billing.Plan;
import com.erp.backend.billing.Plans;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.SecretCipher;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Outgoing webhooks (Yritys plan). An event is written to an outbox in the same transaction as the change
 * that caused it, so a rolled-back change sends nothing. A scheduler posts due deliveries, signed with
 * HMAC-SHA256 over "timestamp.body" (header X-Kentta-Signature: t=..,v1=..), and retries failures after
 * 1 min, 5 min, 30 min, 2 h and 12 h before giving up.
 */
@Service
public class Webhooks {

    public static final Set<String> EVENTS = Set.of("invoice.created", "invoice.paid", "job.completed", "quote.accepted", "survey.answered");
    private static final Duration[] BACKOFF = {Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(12)};
    private static final Logger log = LoggerFactory.getLogger(Webhooks.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    public record HookView(Long id, String url, List<String> events, boolean active, String createdByName, Instant createdAt) {
        static HookView of(WebhookRows.Hook h) {
            return new HookView(h.getId(), h.getUrl(), Arrays.asList(h.getEvents().split(",")), h.isActive(), h.getCreatedByName(), h.getCreatedAt());
        }
    }

    public record Created(HookView hook, String secret) {
    }

    public record DeliveryView(Long id, Long webhookId, String event, String status, int attempts, Integer lastStatusCode, String lastError, Instant createdAt, Instant deliveredAt, Instant nextAttemptAt) {
        static DeliveryView of(WebhookRows.Delivery d) {
            return new DeliveryView(d.getId(), d.getWebhookId(), d.getEvent(), d.getStatus(), d.getAttempts(), d.getLastStatusCode(), d.getLastError(), d.getCreatedAt(), d.getDeliveredAt(), d.getNextAttemptAt());
        }
    }

    private final WebhookRepository hooks;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookTargets targets;
    private final SecretCipher cipher;
    private final Plans plans;
    private final AuditService audit;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    public Webhooks(WebhookRepository hooks, WebhookDeliveryRepository deliveries, WebhookTargets targets, SecretCipher cipher, Plans plans, AuditService audit, ObjectMapper json) {
        this.hooks = hooks;
        this.deliveries = deliveries;
        this.targets = targets;
        this.cipher = cipher;
        this.plans = plans;
        this.audit = audit;
        this.json = json;
    }

    // ---- managing subscriptions (owner) ----

    @Transactional(readOnly = true)
    public List<HookView> list(User user) {
        requireOwner(user);
        return hooks.findByTenantIdOrderByCreatedAtDesc(user.getTenant().getId()).stream().map(HookView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<DeliveryView> recent(User user) {
        requireOwner(user);
        return deliveries.findTop50ByTenantIdOrderByCreatedAtDesc(user.getTenant().getId()).stream().map(DeliveryView::of).toList();
    }

    @Transactional
    public Created create(User user, String url, List<String> events) {
        requireOwner(user);
        return createHook(user, url, events);
    }

    /**
     * A subscription from an automation service (Zapier "REST hooks"): the owner, or an API key with
     * write access, subscribes one event to one address and removes it when the automation is turned off.
     */
    @Transactional
    public Created subscribe(User user, String url, String event) {
        requireOwnerOrWriteKey(user);
        if (event == null || !EVENTS.contains(event)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon tapahtuma.");
        return createHook(user, url, List.of(event));
    }

    @Transactional
    public void unsubscribe(User user, long id) {
        requireOwnerOrWriteKey(user);
        WebhookRows.Hook hook = own(user, id);
        hooks.delete(hook);
        audit.record("WEBHOOK_DELETED", "Webhook", id, hook.getUrl());
    }

    private Created createHook(User user, String url, List<String> events) {
        plans.require(user.getTenant(), Plan.Feature.INTEGRATIONS);
        URI uri = targets.check(url);
        if (events == null || events.isEmpty() || !EVENTS.containsAll(events)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse tapahtumat: " + String.join(", ", EVENTS.stream().sorted().toList()) + ".");
        }
        if (hooks.findByTenantIdOrderByCreatedAtDesc(user.getTenant().getId()).size() >= 25) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Yrityksellä voi olla enintään 25 webhookia.");
        }
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String secret = "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        WebhookRows.Hook hook = new WebhookRows.Hook();
        hook.setTenantId(user.getTenant().getId());
        hook.setUrl(uri.toString());
        hook.setEvents(events.stream().distinct().sorted().collect(Collectors.joining(",")));
        hook.setSecretEncrypted(cipher.encrypt(secret, user.getTenant().getId()));
        hook.setCreatedByName((user.getFirstName() + " " + user.getLastName()).strip());
        hooks.save(hook);
        audit.record("WEBHOOK_CREATED", "Webhook", hook.getId(), hook.getUrl() + " " + hook.getEvents());
        return new Created(HookView.of(hook), secret);
    }

    @Transactional
    public void delete(User user, long id) {
        requireOwner(user);
        WebhookRows.Hook hook = own(user, id);
        hooks.delete(hook);
        audit.record("WEBHOOK_DELETED", "Webhook", id, hook.getUrl());
    }

    /** Queues a "ping" to one webhook so the owner can see it arrive. */
    @Transactional
    public void test(User user, long id) {
        requireOwner(user);
        WebhookRows.Hook hook = own(user, id);
        queue(hook, "ping", Map.of("message", "Kentän testiviesti"));
    }

    // ---- events ----

    /** Records an event for every active webhook of the company that listens to it. Call inside the change's transaction. */
    public void emit(Long tenantId, String event, Map<String, Object> data) {
        if (tenantId == null) return;
        for (WebhookRows.Hook hook : hooks.findByTenantIdAndActiveTrue(tenantId)) {
            if (Arrays.asList(hook.getEvents().split(",")).contains(event)) queue(hook, event, data);
        }
    }

    private void queue(WebhookRows.Hook hook, String event, Map<String, Object> data) {
        WebhookRows.Delivery delivery = new WebhookRows.Delivery();
        delivery.setTenantId(hook.getTenantId());
        delivery.setWebhookId(hook.getId());
        delivery.setEvent(event);
        delivery.setPayload("{}");
        deliveries.save(delivery);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", "evt_" + delivery.getId());
        body.put("event", event);
        body.put("createdAt", delivery.getCreatedAt().toString());
        body.put("data", data);
        try {
            delivery.setPayload(json.writeValueAsString(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        deliveries.save(delivery);
    }

    // ---- sending ----

    @Scheduled(fixedDelayString = "${app.webhooks.interval:PT15S}", initialDelayString = "${app.webhooks.interval:PT15S}")
    public void sendDue() {
        List<WebhookRows.Delivery> due = TenantScope.asSystem(() -> deliveries.findDue(Instant.now(), PageRequest.of(0, 25)));
        for (WebhookRows.Delivery delivery : due) {
            try {
                deliver(delivery);
            } catch (RuntimeException e) {
                log.warn("Webhook delivery {} failed unexpectedly", delivery.getId(), e);
            }
        }
    }

    private void deliver(WebhookRows.Delivery delivery) {
        WebhookRows.Hook hook = TenantScope.asSystem(() -> hooks.findById(delivery.getWebhookId()).orElse(null));
        Integer code = null;
        String error = null;
        if (hook == null || !hook.isActive()) {
            error = "Webhook on poistettu.";
            delivery.setAttempts(BACKOFF.length + 1);
        } else {
            try {
                URI uri = targets.check(hook.getUrl());
                String secret = cipher.decrypt(hook.getSecretEncrypted(), hook.getTenantId());
                long timestamp = Instant.now().getEpochSecond();
                HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "Kentta-Webhooks/1")
                    .header("X-Kentta-Event", delivery.getEvent())
                    .header("X-Kentta-Delivery", "evt_" + delivery.getId())
                    .header("X-Kentta-Signature", "t=" + timestamp + ",v1=" + sign(secret, timestamp + "." + delivery.getPayload()))
                    .POST(HttpRequest.BodyPublishers.ofString(delivery.getPayload(), StandardCharsets.UTF_8)).build();
                HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
                code = response.statusCode();
                if (code < 200 || code >= 300) error = "Vastaanottaja vastasi " + code + ".";
            } catch (ResponseStatusException e) {
                error = e.getReason();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                error = "Yhteys epäonnistui: " + e.getClass().getSimpleName();
            }
        }
        delivery.setAttempts(delivery.getAttempts() + 1);
        delivery.setLastStatusCode(code);
        if (error == null) {
            delivery.setStatus("DELIVERED");
            delivery.setDeliveredAt(Instant.now());
            delivery.setLastError(null);
        } else {
            delivery.setLastError(error.length() > 500 ? error.substring(0, 500) : error);
            if (delivery.getAttempts() > BACKOFF.length) {
                delivery.setStatus("FAILED");
            } else {
                delivery.setNextAttemptAt(Instant.now().plus(BACKOFF[delivery.getAttempts() - 1]));
            }
        }
        TenantScope.asSystem(() -> deliveries.save(delivery));
    }

    /** HMAC-SHA256 of the text with the secret, as lowercase hex. */
    public static String sign(String secret, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private WebhookRows.Hook own(User user, long id) {
        return hooks.findById(id).filter((h) -> h.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Webhookia ei löydy."));
    }

    private static void requireOwnerOrWriteKey(User user) {
        boolean owner = user.getRole() == Role.OWNER && !user.isViaApiKey();
        boolean writeKey = user.isViaApiKey() && user.getRole() == Role.OFFICE;
        if (!owner && !writeKey) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tilaus vaatii kirjoitusoikeudella luodun API-avaimen.");
    }

    /** Example payloads, so an automation tool can show the fields before a real event happens. */
    public static Map<String, Object> sample(String event) {
        Map<String, Object> data = switch (event == null ? "" : event) {
            case "invoice.created", "invoice.paid" -> Map.of("invoiceId", 1048, "number", "L-1048", "status", event.equals("invoice.paid") ? "PAID" : "SENT",
                "total", 1506.00, "dueDate", "2026-12-31", "customerId", 12, "customerName", "Asunto Oy Esimerkki", "jobId", 2408);
            case "job.completed" -> Map.of("jobId", 2408, "name", "Ilmalämpöpumpun asennus", "customerId", 12, "customerName", "Asunto Oy Esimerkki",
                "siteAddress", "Esimerkkikatu 1, 00100 Helsinki");
            case "quote.accepted" -> Map.of("quoteId", 77, "number", "T-1077", "title", "Kylpyhuoneremontti", "total", 12400.00, "customerId", 12,
                "customerName", "Asunto Oy Esimerkki");
            case "survey.answered" -> Map.of("surveyId", 5, "jobId", 2408, "stars", 5, "recommend", 10, "comment", "Siisti ja nopea työ.");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon tapahtuma.");
        };
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", "evt_sample_" + event.replace('.', '_'));
        body.put("event", event);
        body.put("createdAt", Instant.now().toString());
        body.put("data", data);
        return body;
    }

    private static void requireOwner(User user) {
        if (user.getRole() != Role.OWNER || user.isViaApiKey()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Webhookeja hallitsee yrityksen omistaja.");
        }
    }
}
