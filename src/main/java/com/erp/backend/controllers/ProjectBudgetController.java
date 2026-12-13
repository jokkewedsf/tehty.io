package com.erp.backend.controllers;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.ProjectBudgetLine;
import com.erp.backend.services.ProjectBudgetService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * Project cost budgets. Everyone can list a project's budget lines, so hours and materials can be
 * booked to them on the phone. Budgets, costs and re-booking are for admins only.
 */
@RestController
@RequestMapping("/api/projects/{projectId}")
public class ProjectBudgetController {

    private final ProjectBudgetService budgetService;
    private final CurrentTenant currentTenant;

    public ProjectBudgetController(ProjectBudgetService budgetService, CurrentTenant currentTenant) {
        this.budgetService = budgetService;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/budget-lines")
    public List<LineOption> lines(@PathVariable Long projectId) {
        return budgetService.lines(tenantId(), projectId).stream().map(LineOption::from).toList();
    }

    @PostMapping("/budget-lines")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<LineDetail> create(@PathVariable Long projectId, @RequestBody ProjectBudgetService.LineRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(LineDetail.from(budgetService.create(tenantId(), projectId, request)));
    }

    @PutMapping("/budget-lines/{lineId}")
    @PreAuthorize("hasRole('OFFICE')")
    public LineDetail update(@PathVariable Long projectId, @PathVariable Long lineId,
                             @RequestBody ProjectBudgetService.LineRequest request) {
        return LineDetail.from(budgetService.update(tenantId(), projectId, lineId, request));
    }

    @DeleteMapping("/budget-lines/{lineId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long lineId) {
        budgetService.delete(tenantId(), projectId, lineId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/cost-report")
    @PreAuthorize("hasRole('OFFICE')")
    public ProjectBudgetService.CostReport report(@PathVariable Long projectId) {
        return budgetService.report(tenantId(), projectId);
    }

    @GetMapping("/purchases")
    @PreAuthorize("hasRole('OFFICE')")
    public List<ProjectBudgetService.PurchaseLine> purchases(@PathVariable Long projectId) {
        return budgetService.purchases(tenantId(), projectId);
    }

    @PutMapping("/timesheets/{entryId}/budget-line")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<Void> bookTimesheet(@PathVariable Long projectId, @PathVariable Long entryId,
                                              @RequestBody BookingRequest request) {
        budgetService.bookTimesheet(tenantId(), projectId, entryId, request.budgetLineId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/materials/{jobMaterialId}/budget-line")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<Void> bookMaterial(@PathVariable Long projectId, @PathVariable Long jobMaterialId,
                                             @RequestBody BookingRequest request) {
        budgetService.bookMaterial(tenantId(), projectId, jobMaterialId, request.budgetLineId());
        return ResponseEntity.noContent().build();
    }

    private Long tenantId() {
        return currentTenant.requireUser().getTenant().getId();
    }

    public record BookingRequest(Long budgetLineId) {
    }

    /** What anyone booking costs needs: no budget figures. */
    public record LineOption(Long id, String code, String name, String costType) {
        static LineOption from(ProjectBudgetLine line) {
            return new LineOption(line.getId(), line.getCode(), line.getName(), line.getCostType().name());
        }
    }

    public record LineDetail(Long id, String code, String name, String costType, BigDecimal budgetAmount, BigDecimal budgetHours) {
        static LineDetail from(ProjectBudgetLine line) {
            return new LineDetail(line.getId(), line.getCode(), line.getName(), line.getCostType().name(),
                line.getBudgetAmount(), line.getBudgetHours());
        }
    }
}
