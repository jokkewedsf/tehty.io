package com.erp.backend.controllers;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;

    public AuthController(UserRepository userRepository,
                         TenantRepository tenantRepository,
                         PasswordEncoder passwordEncoder,
                         AuthenticationManager authenticationManager) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody LoginRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.email(), request.password())
            );

            User user = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

            Map<String, Object> body = new HashMap<>();
            body.put("token", "demo-token-" + user.getId());
            body.put("email", user.getEmail());
            body.put("role", user.getRole().name());
            body.put("tenantId", user.getTenant() != null ? user.getTenant().getId() : null);
            body.put("name", user.getFirstName() + " " + user.getLastName());
            body.put("message", "Login successful");
            return ResponseEntity.ok(body);
        } catch (AuthenticationException e) {
            Map<String, Object> body = new HashMap<>();
            body.put("message", "Invalid email or password");
            return ResponseEntity.status(401).body(body);
        }
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                                       @RequestBody RegisterRequest request) {
        String effectiveTenant = tenantId != null && !tenantId.isBlank() ? tenantId : request.tenantSubdomain();
        Tenant tenant = tenantRepository.findBySubdomain(effectiveTenant)
            .orElseGet(() -> {
                Tenant newTenant = new Tenant();
                newTenant.setName(request.companyName());
                newTenant.setSubdomain(effectiveTenant);
                return tenantRepository.save(newTenant);
            });

        User user = new User();
        user.setTenant(tenant);
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());
        user.setEmail(request.email());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setRole(Role.ADMIN);
        userRepository.save(user);

        Map<String, Object> body = new HashMap<>();
        body.put("tenantId", tenant.getId());
        body.put("subdomain", tenant.getSubdomain());
        body.put("message", "Tenant and admin user created");
        return ResponseEntity.ok(body);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "ok");
        return ResponseEntity.ok(response);
    }

    public record LoginRequest(String email, String password) {
    }

    public record RegisterRequest(String companyName, String tenantSubdomain, String firstName, String lastName,
                                 String email, String password) {
    }
}
