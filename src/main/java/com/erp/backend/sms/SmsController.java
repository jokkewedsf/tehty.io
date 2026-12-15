package com.erp.backend.sms;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

@RestController
public class SmsController {

    private final CustomerSms sms;

    public SmsController(CustomerSms sms) {
        this.sms = sms;
    }

    public record Arrival(int minutes) {
    }

    @PostMapping("/api/projects/{id}/sms/arrival")
    public Map<String, Object> arrival(@AuthenticationPrincipal User user, @PathVariable long id, @RequestBody Arrival body) {
        return Map.of("queued", true, "message", sms.arrival(user, id, body == null ? 15 : body.minutes()));
    }

    @GetMapping("/api/projects/{id}/sms")
    public List<Map<String, Object>> history(@AuthenticationPrincipal User user, @PathVariable long id) {
        return sms.history(user, id);
    }
}
