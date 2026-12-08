package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.WorkType;
import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.services.ProjectBudgetService;
import com.erp.backend.services.TimesheetService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/timesheets")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class TimesheetController {

    private final TimesheetService timesheetService;
    private final ProjectBudgetService budgetService;
    private final CurrentTenant currentTenant;

    public TimesheetController(TimesheetService timesheetService, ProjectBudgetService budgetService,
                               CurrentTenant currentTenant) {
        this.timesheetService = timesheetService;
        this.budgetService = budgetService;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/project/{projectId}")
    public ResponseEntity<List<TimesheetSummary>> listByProject(@CompanyId Long tenantId,
                                                                 @PathVariable Long projectId) {
        return ResponseEntity.ok(timesheetService.findByProject(tenantId, projectId).stream()
            .map(TimesheetSummary::from).collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<TimesheetSummary> create(@CompanyId Long tenantId,
                                                   @RequestBody CreateTimesheetRequest request) {
        User current = currentTenant.requireUser();
        // Field workers log their own hours. Admins may log them for anyone in their company.
        Long userId = current.getRole() == Role.ADMIN && request.userId() != null ? request.userId() : current.getId();
        Long companyId = current.getTenant().getId();
        if (request.projectId() == null) throw new IllegalArgumentException("Valitse työ");
        return ResponseEntity.ok(TimesheetSummary.from(timesheetService.create(
            companyId, userId, request.projectId(), request.workTypeId(), request.workDate(),
            request.startTime(), request.endTime(), request.breakMinutes(), request.description(),
            budgetService.lineOrNull(companyId, request.projectId(), request.budgetLineId()))));
    }

    public record CreateTimesheetRequest(Long userId, Long projectId, Long workTypeId, LocalDate workDate,
                                        LocalTime startTime, LocalTime endTime, BigDecimal breakMinutes,
                                        String description, Long budgetLineId) { }

    public record TimesheetSummary(Long id, Long projectId, Long workTypeId, LocalDate workDate,
                                  LocalTime startTime, LocalTime endTime, BigDecimal totalHours,
                                  String status, String description, String workTypeName,
                                  Long budgetLineId, String budgetLineCode) {
        static TimesheetSummary from(TimesheetEntry entry) {
            WorkType workType = entry.getWorkType();
            return new TimesheetSummary(entry.getId(), entry.getProject().getId(),
                workType == null ? null : workType.getId(), entry.getWorkDate(), entry.getStartTime(),
                entry.getEndTime(), entry.getTotalHours(), entry.getStatus().name(), entry.getDescription(),
                workType == null ? null : workType.getName(),
                entry.getBudgetLine() == null ? null : entry.getBudgetLine().getId(),
                entry.getBudgetLine() == null ? null : entry.getBudgetLine().getCode());
        }
    }
}