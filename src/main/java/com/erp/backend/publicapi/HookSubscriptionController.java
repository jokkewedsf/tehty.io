package com.erp.backend.publicapi;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

/** REST hooks for automation tools (Zapier): subscribe one event, unsubscribe, and example payloads. */
@RestController
public class HookSubscriptionController {

    public record Subscribe(String url, String event) {
    }

    private final Webhooks webhooks;

    public HookSubscriptionController(Webhooks webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/api/hooks")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> subscribe(@AuthenticationPrincipal User user, @RequestBody Subscribe body) {
        Webhooks.Created created = webhooks.subscribe(user, body == null ? null : body.url(), body == null ? null : body.event());
        return Map.of("id", created.hook().id(), "secret", created.secret());
    }

    @DeleteMapping("/api/hooks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@AuthenticationPrincipal User user, @PathVariable long id) {
        webhooks.unsubscribe(user, id);
    }

    @GetMapping("/api/hooks/samples/{event}")
    public Map<String, Object> sample(@PathVariable String event) {
        return Webhooks.sample(event);
    }
}
