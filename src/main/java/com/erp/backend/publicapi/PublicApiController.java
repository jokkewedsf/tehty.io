package com.erp.backend.publicapi;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

/** API keys and webhooks, managed by the company owner (Asetukset > Rajapinta). */
@RestController
@RequestMapping("/api/developer")
public class PublicApiController {

    public record KeyRequest(String name, String access, java.time.LocalDate expiresOn) {
    }

    public record HookRequest(String url, List<String> events) {
    }

    private final ApiKeys keys;
    private final Webhooks webhooks;

    public PublicApiController(ApiKeys keys, Webhooks webhooks) {
        this.keys = keys;
        this.webhooks = webhooks;
    }

    @GetMapping("/keys")
    public List<ApiKeys.KeyView> keys(@AuthenticationPrincipal User user) {
        return keys.list(user);
    }

    @PostMapping("/keys")
    public ApiKeys.Created createKey(@AuthenticationPrincipal User user, @RequestBody KeyRequest request) {
        return keys.create(user, request.name(), request.access(), request.expiresOn());
    }

    @DeleteMapping("/keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeKey(@AuthenticationPrincipal User user, @PathVariable long id) {
        keys.revoke(user, id);
    }

    @GetMapping("/webhooks")
    public Map<String, Object> webhooks(@AuthenticationPrincipal User user) {
        return Map.of("webhooks", webhooks.list(user), "deliveries", webhooks.recent(user), "events", Webhooks.EVENTS.stream().sorted().toList());
    }

    @PostMapping("/webhooks")
    public Webhooks.Created createWebhook(@AuthenticationPrincipal User user, @RequestBody HookRequest request) {
        return webhooks.create(user, request.url(), request.events());
    }

    @DeleteMapping("/webhooks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteWebhook(@AuthenticationPrincipal User user, @PathVariable long id) {
        webhooks.delete(user, id);
    }

    @PostMapping("/webhooks/{id}/test")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void testWebhook(@AuthenticationPrincipal User user, @PathVariable long id) {
        webhooks.test(user, id);
    }
}
