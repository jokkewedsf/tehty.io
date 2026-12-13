package com.erp.backend.controllers;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;
import com.erp.backend.entities.UserInvite;
import com.erp.backend.services.AccountService;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.LoginAttemptService;
import com.erp.backend.services.TokenService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;
    private final LoginAttemptService loginAttempts;
    private final AccountService accountService;
    private final CurrentTenant currentTenant;
    private final AuditService audit;

    public AuthController(AuthenticationManager authenticationManager,
                          TokenService tokenService,
                          LoginAttemptService loginAttempts,
                          AccountService accountService,
                          CurrentTenant currentTenant,
                          AuditService audit) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.loginAttempts = loginAttempts;
        this.accountService = accountService;
        this.currentTenant = currentTenant;
        this.audit = audit;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request) {
        String email = request.email() == null ? "" : request.email().trim().toLowerCase(java.util.Locale.ROOT);
        if (loginAttempts.isLocked(email)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("message", "Liian monta epäonnistunutta yritystä. Yritä uudelleen 15 minuutin kuluttua."));
        }
        try {
            Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email, request.password()));
            loginAttempts.succeeded(email);
            User user = (User) authentication.getPrincipal();
            audit.recordFor(user, "auth.login", null);
            return ResponseEntity.ok(session(user));
        } catch (AuthenticationException e) {
            loginAttempts.failed(email);
            audit.recordFailedLogin(email);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "Virheellinen sähköposti tai salasana"));
        }
    }

    /** Self-serve sign-up: creates the company and its first admin, and logs the admin in. */
    @PostMapping("/signup")
    public ResponseEntity<Map<String, Object>> signUp(@RequestBody AccountService.SignUp request) {
        User admin = accountService.signUp(request);
        audit.recordFor(admin, "account.signup", "Yritys: " + admin.getTenant().getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(session(admin));
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return profile(currentTenant.requireUser());
    }

    /** Lets the invite page show who is invited to which company before a password is chosen. */
    @GetMapping("/invites/{token}")
    public Map<String, Object> invite(@PathVariable String token) {
        UserInvite invite = accountService.findUsableInvite(token);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", invite.getEmail());
        body.put("firstName", invite.getFirstName());
        body.put("lastName", invite.getLastName());
        body.put("company", invite.getTenant().getName());
        body.put("role", invite.getRole().name());
        return body;
    }

    @PostMapping("/invites/accept")
    public ResponseEntity<Map<String, Object>> acceptInvite(@RequestBody AcceptInviteRequest request) {
        User user = accountService.acceptInvite(request.token(), request.password());
        audit.recordFor(user, "invite.accepted", "Rooli: " + user.getRole().name());
        return ResponseEntity.status(HttpStatus.CREATED).body(session(user));
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    private Map<String, Object> session(User user) {
        TokenService.IssuedToken token = tokenService.issue(user);
        Map<String, Object> body = profile(user);
        body.put("token", token.value());
        body.put("expiresAt", token.expiresAt().toString());
        return body;
    }

    private static Map<String, Object> profile(User user) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", user.getId());
        body.put("email", user.getEmail());
        body.put("name", user.getFirstName() + " " + user.getLastName());
        body.put("role", user.getRole().name());
        body.put("tenantId", user.getTenant().getId());
        body.put("company", user.getTenant().getName());
        return body;
    }

    public record LoginRequest(String email, String password) {
    }

    public record AcceptInviteRequest(String token, String password) {
    }
}
