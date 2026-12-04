package com.erp.backend.controllers;

import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.WorkType;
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

    public TimesheetController(TimesheetService timesheetService) {
        this.timesheetService = timesheetService;
    }

    @GetMapping("/project/{projectId}")
    public ResponseEntity<List<TimesheetSummary>> listByProject(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                                 @PathVariable Long projectId) {
        return ResponseEntity.ok(timesheetService.findByProject(tenantId, projectId).stream()
            .map(TimesheetSummary::from).collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<TimesheetSummary> create(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                   @RequestBody CreateTimesheetRequest request) {
        return ResponseEntity.ok(TimesheetSummary.from(timesheetService.create(
            tenantId, request.userId(), request.projectId(), request.workTypeId(), request.workDate(),
            request.startTime(), request.endTime(), request.breakMinutes(), request.description())));
    }

    public record CreateTimesheetRequest(Long userId, Long projectId, Long workTypeId, LocalDate workDate,
                                        LocalTime startTime, LocalTime endTime, BigDecimal breakMinutes,
                                        String description) { }

    public record TimesheetSummary(Long id, Long projectId, Long workTypeId, LocalDate workDate,
                                  LocalTime startTime, LocalTime endTime, BigDecimal totalHours,
                                  String status, String description) {
        static TimesheetSummary from(TimesheetEntry entry) {
            WorkType workType = entry.getWorkType();
            return new TimesheetSummary(entry.getId(), entry.getProject().getId(),
                workType == null ? null : workType.getId(), entry.getWorkDate(), entry.getStartTime(),
                entry.getEndTime(), entry.getTotalHours(), entry.getStatus().name(), entry.getDescription());
        }
    }
}