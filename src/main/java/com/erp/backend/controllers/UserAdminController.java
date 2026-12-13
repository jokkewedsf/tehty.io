package com.erp.backend.controllers;

import com.erp.backend.services.AuditService;
import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;
import com.erp.backend.entities.UserInvite;
import com.erp.backend.services.AccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The company's users and invites. Admins only (see SecurityConfig: /api/admin/**). */
@RestController
@RequestMapping("/api/admin")
public class UserAdminController {

    private final AccountService accountService;
    private final CurrentTenant currentTenant;
    private final AuditService audit;
    private final String appUrl;

    public UserAdminController(AccountService accountService,
                               CurrentTenant currentTenant,
                               AuditService audit,
                               @Value("${app.public-url:}") String appUrl) {
        this.accountService = accountService;
        this.currentTenant = currentTenant;
        this.audit = audit;
        this.appUrl = appUrl.replaceAll("/+$", "");
    }

    @GetMapping("/users")
    public List<Map<String, Object>> users() {
        return accountService.users(currentTenant.requireUser().getTenant().getId()).stream()
            .map(UserAdminController::user)
            .toList();
    }

    @PatchMapping("/users/{id}")
    public Map<String, Object> setActive(@PathVariable Long id, @RequestBody ActiveRequest request) {
        User changed = accountService.setActive(currentTenant.requireUser(), id, request.active());
        audit.record(changed.isActive() ? "user.activated" : "user.deactivated", "User", changed.getId(), changed.getEmail());
        return user(changed);
    }

    @GetMapping("/invites")
    public List<Map<String, Object>> invites() {
        return accountService.openInvites(currentTenant.requireUser().getTenant().getId()).stream()
            .map(invite -> invite(invite, null))
            .toList();
    }

    /**
     * Creates an invite. The response carries the invite link once; it is not stored and
     * cannot be shown again. Until email sending exists, the admin passes the link on.
     */
    @PostMapping("/invites")
    public ResponseEntity<Map<String, Object>> createInvite(@RequestBody AccountService.NewInvite request) {
        AccountService.CreatedInvite created = accountService.invite(currentTenant.requireUser(), request);
        String link = publicUrl() + "/kutsu/?token=" + created.token();
        audit.record("invite.created", "UserInvite", created.invite().getId(),
            created.invite().getEmail() + ", rooli " + created.invite().getRole().name());
        return ResponseEntity.status(HttpStatus.CREATED).body(invite(created.invite(), link));
    }

    /** The configured address, or the one this request came to when the site is served by this server. */
    private String publicUrl() {
        if (!appUrl.isBlank()) return appUrl;
        return org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    @DeleteMapping("/invites/{id}")
    public ResponseEntity<Void> revokeInvite(@PathVariable Long id) {
        accountService.revokeInvite(currentTenant.requireUser().getTenant().getId(), id);
        audit.record("invite.revoked", "UserInvite", id, null);
        return ResponseEntity.noContent().build();
    }

    private static Map<String, Object> user(User user) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", user.getId());
        body.put("name", user.getFirstName() + " " + user.getLastName());
        body.put("email", user.getEmail());
        body.put("role", user.getRole().name());
        body.put("active", user.isActive());
        return body;
    }

    private static Map<String, Object> invite(UserInvite invite, String link) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", invite.getId());
        body.put("email", invite.getEmail());
        body.put("name", invite.getFirstName() + " " + invite.getLastName());
        body.put("role", invite.getRole().name());
        body.put("expiresAt", invite.getExpiresAt().toString());
        if (link != null) body.put("link", link);
        return body;
    }

    public record ActiveRequest(boolean active) {
    }
}
