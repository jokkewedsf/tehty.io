package com.erp.backend.controllers;

import com.erp.backend.demo.DemoService;
import com.erp.backend.platform.Impersonation;
import com.erp.backend.platform.PlatformAdmins;
import com.erp.backend.entities.Tenant;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import com.erp.backend.provisioning.ProvisioningService;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.tenancy.HostMatch;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;
import org.springframework.web.bind.annotation.RequestHeader;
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

    /** False on a company's own server (Oma palvelin): one company, no public sign-up. */
    @org.springframework.beans.factory.annotation.Value("${app.signup.enabled:true}")
    private boolean signupEnabled;


    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;
    private final LoginAttemptService loginAttempts;
    private final AccountService accountService;
    private final CurrentTenant currentTenant;
    private final AuditService audit;
    private final ProvisioningService provisioning;
    private final TenantAddresses addresses;
    private final UserRepository users;
    private final PlatformAdmins platformAdmins;
    private final DemoService demos;

    public AuthController(AuthenticationManager authenticationManager,
                          TokenService tokenService,
                          LoginAttemptService loginAttempts,
                          AccountService accountService,
                          CurrentTenant currentTenant,
                          AuditService audit,
                          ProvisioningService provisioning,
                          TenantAddresses addresses,
                          UserRepository users,
                          PlatformAdmins platformAdmins,
                          DemoService demos) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.loginAttempts = loginAttempts;
        this.accountService = accountService;
        this.currentTenant = currentTenant;
        this.audit = audit;
        this.provisioning = provisioning;
        this.addresses = addresses;
        this.users = users;
        this.platformAdmins = platformAdmins;
        this.demos = demos;
    }

    /**
     * Logs a prospect into a demo from its share link: as the owner, or as a technician to show the
     * phone view. No password: the link is the key, and it stops working when the demo expires.
     */
    @PostMapping("/demo")
    public ResponseEntity<Map<String, Object>> demoLogin(@RequestBody DemoLoginRequest request, HttpServletRequest http) {
        User user = demos.userForShareLink(request.token(), "TECHNICIAN".equals(request.as()));
        HostMatch host = host(http);
        if (user == null || (host.isTenant() && !host.tenantId().equals(user.getTenant().getId()))) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Demolinkki ei ole voimassa"));
        }
        audit.recordFor(user, "demo.opened", "TECHNICIAN".equals(request.as()) ? "asentajana" : "omistajana");
        return ResponseEntity.ok(session(user));
    }

    /** Puts a demo back to its starting state and logs the caller in again (the demo's people are recreated). */
    @PostMapping("/demo-reset")
    public Map<String, Object> demoReset() {
        User current = currentTenant.requireUser();
        if (!current.getTenant().isDemo()) throw new IllegalStateException("Vain demon voi palauttaa alkutilaan");
        User owner = demos.reset(current.getTenant().getId());
        return session(TenantScope.asSystem(() -> users.findWithTenantById(owner.getId())).orElseThrow());
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request, HttpServletRequest http) {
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
            // At a company's own address only its users can log in; the answer is the same as for a
            // wrong password, so the address does not reveal who has an account elsewhere.
            HostMatch host = host(http);
            if (host.isTenant() && !host.tenantId().equals(user.getTenant().getId())) {
                throw new org.springframework.security.authentication.BadCredentialsException("other company");
            }
            if (user.getTenant().getStatus() == Tenant.Status.DELETED) {
                throw new org.springframework.security.authentication.BadCredentialsException("deleted company");
            }
            if (!user.getTenant().isActive()) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", "Yrityksen tili on jäädytetty. Ota yhteyttä Kentän tukeen."));
            }
            TenantScope.asSystem(() -> users.touchLastLogin(user.getId(), java.time.Instant.now()));
            audit.recordFor(user, "auth.login", null);
            return ResponseEntity.ok(session(user));
        } catch (AuthenticationException e) {
            loginAttempts.failed(email);
            audit.recordFailedLogin(email);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "Virheellinen sähköposti tai salasana"));
        }
    }

    /**
     * Self-serve sign-up: provisions the company with its owner and logs the owner in. Send an
     * Idempotency-Key header so a repeated submit returns the same company instead of an error.
     */
    @PostMapping("/signup")
    public ResponseEntity<Map<String, Object>> signUp(@RequestBody AccountService.SignUp request,
                                                      @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                      HttpServletRequest http) {
        if (host(http).isTenant()) {
            throw new IllegalArgumentException("Uuden yrityksen voi luoda vain palvelun pääosoitteessa");
        }
        if (!signupEnabled) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN,
                "Tällä palvelimella ei voi luoda uusia yrityksiä. Pyydä tunnukset yrityksesi pääkäyttäjältä.");
        }
        ProvisioningService.Result result = provisioning.provision(new ProvisioningService.Request(
            key == null || key.isBlank() ? "signup:" + UUID.randomUUID() : "signup:" + key,
            request.companyName(), request.businessId(), null,
            request.firstName(), request.lastName(), request.email(), request.password()));
        User owner = TenantScope.asSystem(() -> users.findWithTenantById(result.ownerUserId())).orElseThrow();
        if (!result.repeated()) audit.recordFor(owner, "account.signup", "Yritys: " + owner.getTenant().getName());
        return ResponseEntity.status(result.repeated() ? HttpStatus.OK : HttpStatus.CREATED).body(session(owner));
    }

    /** The company whose address this is, for its login page. Empty at the service's own address. */
    @GetMapping("/tenant")
    public Map<String, Object> tenant(HttpServletRequest http) {
        HostMatch host = host(http);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", host.kind().name());
        if (host.isTenant()) {
            body.put("name", host.tenantName());
            body.put("slug", host.slug());
        }
        return body;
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
    public ResponseEntity<Map<String, Object>> acceptInvite(@RequestBody AcceptInviteRequest request, HttpServletRequest http) {
        HostMatch host = host(http);
        if (host.isTenant() && !host.tenantId().equals(accountService.findUsableInvite(request.token()).getTenant().getId())) {
            throw new IllegalArgumentException("Kutsu ei ole voimassa");
        }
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

    private static HostMatch host(HttpServletRequest http) {
        return http.getAttribute(HostMatch.REQUEST_ATTRIBUTE) instanceof HostMatch host ? host : HostMatch.ROOT;
    }

    private Map<String, Object> profile(User user) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", user.getId());
        body.put("email", user.getEmail());
        body.put("name", user.getFirstName() + " " + user.getLastName());
        body.put("role", user.getRole().name());
        body.put("tenantId", user.getTenant().getId());
        body.put("company", user.getTenant().getName());
        body.put("slug", user.getTenant().getSubdomain());
        body.put("url", addresses.urlFor(user.getTenant()));
        Impersonation impersonation = Impersonation.current();
        body.put("platformAdmin", impersonation == null && platformAdmins.isPlatformAdmin(user));
        body.put("impersonatedBy", impersonation == null ? null : impersonation.adminEmail());
        body.put("demo", user.getTenant().isDemo());
        body.put("demoExpiresAt", user.getTenant().getDemoExpiresAt());
        return body;
    }

    public record LoginRequest(String email, String password) {
    }

    public record AcceptInviteRequest(String token, String password) {
    }

    /** as: OWNER (default) or TECHNICIAN. */
    public record DemoLoginRequest(String token, String as) {
    }
}
