package com.erp.backend.messages;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

@RestController
public class CustomerMessageController {

    public record SendRequest(String kind, String subject, String body) {
    }

    private final CustomerMessages messages;

    public CustomerMessageController(CustomerMessages messages) {
        this.messages = messages;
    }

    @GetMapping("/api/projects/{projectId}/messages")
    public List<CustomerMessages.MessageView> list(@AuthenticationPrincipal User user, @PathVariable long projectId) {
        return messages.list(user, projectId);
    }

    @GetMapping("/api/projects/{projectId}/messages/draft")
    public CustomerMessages.Draft draft(@AuthenticationPrincipal User user, @PathVariable long projectId,
                                        @RequestParam String kind, @RequestParam(required = false) Integer eta) {
        return messages.draft(user, projectId, kind, eta);
    }

    @PostMapping("/api/projects/{projectId}/messages")
    public CustomerMessages.MessageView send(@AuthenticationPrincipal User user, @PathVariable long projectId, @RequestBody SendRequest request) {
        return messages.send(user, projectId, request.kind(), request.subject(), request.body());
    }
}
