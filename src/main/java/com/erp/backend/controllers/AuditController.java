package com.erp.backend.controllers;

import java.time.Instant;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.AuditEntry;
import com.erp.backend.services.AuditService;

/** The company's audit log. Owners only (see SecurityConfig: /api/admin/**). */
@RestController
@RequestMapping("/api/admin/audit-log")
public class AuditController {

    private final AuditService audit;
    private final CurrentTenant currentTenant;

    public AuditController(AuditService audit, CurrentTenant currentTenant) {
        this.audit = audit;
        this.currentTenant = currentTenant;
    }

    @GetMapping
    public List<Row> latest(@RequestParam(defaultValue = "100") int limit) {
        return audit.latest(currentTenant.requireUser().getTenant().getId(), limit).stream().map(Row::from).toList();
    }

    public record Row(Instant at, String actor, boolean impersonated, String action, String entityType, String entityId,
                      String details, String ipAddress) {
        static Row from(AuditEntry entry) {
            return new Row(entry.getCreatedAt(), entry.getActorEmail(), entry.getImpersonatorUserId() != null,
                entry.getAction(), entry.getEntityType(), entry.getEntityId(), entry.getDetails(), entry.getIpAddress());
        }
    }
}
