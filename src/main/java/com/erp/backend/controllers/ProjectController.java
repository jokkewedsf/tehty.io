package com.erp.backend.controllers;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.TimesheetService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/projects")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class ProjectController {

    private final ProjectRepository projectRepository;
    private final TenantRepository tenantRepository;
    private final TimesheetService timesheetService;

    public ProjectController(ProjectRepository projectRepository, TenantRepository tenantRepository,
                             TimesheetService timesheetService) {
        this.projectRepository = projectRepository;
        this.tenantRepository = tenantRepository;
        this.timesheetService = timesheetService;
    }

    @GetMapping
    public ResponseEntity<List<ProjectSummary>> listProjects(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(projectRepository.findByTenantId(tenantId).stream()
            .map(ProjectSummary::from)
            .collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<ProjectSummary> createProject(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                        @RequestBody CreateProjectRequest request) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));
        Project project = new Project();
        project.setTenant(tenant);
        project.setName(request.name());
        project.setClientName(request.clientName());
        project.setStatus(request.status() == null ? ProjectStatus.PLANNING : ProjectStatus.valueOf(request.status().toUpperCase()));
        project.setStartDate(request.startDate() == null ? LocalDate.now() : request.startDate());
        project.setEndDate(request.endDate() == null ? LocalDate.now().plusDays(90) : request.endDate());
        project.setBudget(request.budget() == null ? BigDecimal.ZERO : request.budget());
        project.setRealizedCost(BigDecimal.ZERO);
        project.setProgressPercent(BigDecimal.ZERO);
        return ResponseEntity.ok(ProjectSummary.from(projectRepository.save(project)));
    }

    public record CreateProjectRequest(String name,
                                       String clientName,
                                       BigDecimal budget,
                                       LocalDate startDate,
                                       LocalDate endDate,
                                       String status) {
    }

    public record ProjectSummary(Long id, String name, String clientName, String status,
                                 LocalDate startDate, LocalDate endDate,
                                 BigDecimal budget, BigDecimal progressPercent) {
        static ProjectSummary from(Project project) {
            return new ProjectSummary(project.getId(), project.getName(), project.getClientName(),
                project.getStatus() == null ? null : project.getStatus().name(), project.getStartDate(),
                project.getEndDate(), project.getBudget(), project.getProgressPercent());
        }
    }

    @GetMapping("/{projectId}/profitability")
    public ResponseEntity<ProjectProfitability> profitability(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                              @PathVariable Long projectId) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Project not found for tenant: " + tenantId));
        var entries = timesheetService.findByProject(tenantId, projectId);
        BigDecimal actualHours = entries.stream().map(entry -> entry.getTotalHours() == null ? BigDecimal.ZERO : entry.getTotalHours())
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal laborRevenue = entries.stream().map(entry -> entry.getWorkType() == null ? BigDecimal.ZERO
            : entry.getTotalHours().multiply(entry.getWorkType().getHourlyRate()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal laborCost = entries.stream().map(entry -> entry.getWorkType() == null ? BigDecimal.ZERO
            : entry.getTotalHours().multiply(entry.getWorkType().getCostRate()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal grossProfit = laborRevenue.subtract(laborCost);
        return ResponseEntity.ok(new ProjectProfitability(project.getId(), project.getBudget(), actualHours,
            laborRevenue, laborCost, grossProfit, project.getBudget().subtract(laborCost)));
    }

    public record ProjectProfitability(Long projectId, BigDecimal budget, BigDecimal actualHours,
                                       BigDecimal laborRevenue, BigDecimal laborCost,
                                       BigDecimal grossProfit, BigDecimal remainingBudget) { }
}