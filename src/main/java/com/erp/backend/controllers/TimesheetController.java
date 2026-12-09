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

    /** Hours between two dates. Admins see everyone (or one person with userId); field workers only their own. */
    @GetMapping
    public List<TimesheetRow> list(@CompanyId Long tenantId,
                                   @RequestParam LocalDate from,
                                   @RequestParam LocalDate to,
                                   @RequestParam(required = false) Long userId) {
        User current = currentTenant.requireUser();
        Long person = current.getRole() == Role.ADMIN ? userId : current.getId();
        return timesheetService.findInRange(tenantId, from, to, person).stream().map(TimesheetRow::from).toList();
    }

    @PostMapping("/approve")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public java.util.Map<String, Integer> approve(@CompanyId Long tenantId, @RequestBody ApproveRequest request) {
        return java.util.Map.of("approved", timesheetService.approve(tenantId, request.ids()));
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

    public record ApproveRequest(List<Long> ids) { }

    public record TimesheetRow(Long id, LocalDate workDate, LocalTime startTime, LocalTime endTime, BigDecimal totalHours,
                               Long userId, String userName, Long projectId, String projectCode, String projectName,
                               String workTypeName, String description, String status) {
        static TimesheetRow from(TimesheetEntry entry) {
            return new TimesheetRow(entry.getId(), entry.getWorkDate(), entry.getStartTime(), entry.getEndTime(),
                entry.getTotalHours(), entry.getUser().getId(),
                entry.getUser().getFirstName() + " " + entry.getUser().getLastName(),
                entry.getProject().getId(), entry.getProject().getCode(), entry.getProject().getName(),
                entry.getWorkType() == null ? null : entry.getWorkType().getName(), entry.getDescription(),
                entry.getStatus().name());
        }
    }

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