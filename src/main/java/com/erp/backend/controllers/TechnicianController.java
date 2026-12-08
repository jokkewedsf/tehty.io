package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.UserRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Who can be scheduled for jobs: every active user in the company, field workers first.
 * Admins are included because in a small firm the owner often does the installations.
 */
@RestController
@RequestMapping("/api/technicians")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class TechnicianController {

    /** Calendar colours, given out in a stable order. */
    private static final String[] COLOURS = {"#1f4d3a", "#234056", "#8a5a12", "#8f2d24", "#5b3f7a", "#2f6b6b", "#6b4a2f", "#3d5a1f"};

    private final UserRepository userRepository;

    public TechnicianController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<TechnicianSummary> list(@CompanyId Long tenantId) {
        List<User> users = userRepository.findByTenant(tenantId).stream()
            .filter(User::isActive)
            .sorted(Comparator.comparing(User::getId))
            .toList();
        List<TechnicianSummary> result = new ArrayList<>();
        for (int i = 0; i < users.size(); i++) {
            User user = users.get(i);
            result.add(new TechnicianSummary(user.getId(), user.getFirstName() + " " + user.getLastName(),
                COLOURS[i % COLOURS.length], "", user.getRole().name()));
        }
        result.sort(Comparator.comparing((TechnicianSummary tech) -> !Role.FIELD_WORKER.name().equals(tech.role())));
        return result;
    }

    public record TechnicianSummary(Long id, String name, String color, String phone, String role) {}
}
