package com.erp.backend.controllers;

import com.erp.backend.entities.User;
import com.erp.backend.repositories.UserRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/technicians")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class TechnicianController {

    private static final Map<String, String[]> PROFILES = Map.of(
        "field@demo.local", new String[]{"#1f4d3a", "040 111 2201"},
        "aino@demo.local", new String[]{"#234056", "040 111 2202"},
        "leo@demo.local", new String[]{"#8a5a12", "040 111 2203"},
        "sara@demo.local", new String[]{"#8f2d24", "040 111 2204"}
    );

    private final UserRepository userRepository;

    public TechnicianController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping
    public ResponseEntity<List<TechnicianSummary>> list(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(userRepository.findFieldWorkers(tenantId).stream().map(this::summarize).toList());
    }

    private TechnicianSummary summarize(User user) {
        String[] profile = PROFILES.getOrDefault(user.getEmail(), new String[]{"#1f4d3a", ""});
        return new TechnicianSummary(user.getId(), user.getFirstName() + " " + user.getLastName(), profile[0], profile[1]);
    }

    public record TechnicianSummary(Long id, String name, String color, String phone) {}
}
