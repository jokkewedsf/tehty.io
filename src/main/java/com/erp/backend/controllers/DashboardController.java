package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.services.DashboardService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<DashboardService.DashboardSummary> getSummary(@CompanyId Long tenantId) {
        return ResponseEntity.ok(dashboardService.getSummary(tenantId));
    }
}
