package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.WorkType;
import com.erp.backend.services.WorkTypeService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/worktypes")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class WorkTypeController {

    private final WorkTypeService workTypeService;

    public WorkTypeController(WorkTypeService workTypeService) {
        this.workTypeService = workTypeService;
    }

    @GetMapping
    public ResponseEntity<List<WorkTypeSummary>> listWorkTypes(@CompanyId Long tenantId) {
        return ResponseEntity.ok(workTypeService.findByTenant(tenantId).stream()
            .map(WorkTypeSummary::from)
            .collect(Collectors.toList()));
    }

    @PostMapping
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<WorkTypeSummary> createWorkType(@CompanyId Long tenantId,
                                                         @RequestBody CreateWorkTypeRequest request) {
        WorkType workType = workTypeService.createWorkType(
            tenantId,
            request.name(),
            request.code(),
            request.hourlyRate(),
            request.costRate(),
            request.billable(),
            request.description()
        );
        return ResponseEntity.ok(WorkTypeSummary.from(workType));
    }

    @PutMapping("/{workTypeId}")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public WorkTypeSummary updateWorkType(@CompanyId Long tenantId, @PathVariable Long workTypeId,
                                          @RequestBody CreateWorkTypeRequest request) {
        return WorkTypeSummary.from(workTypeService.updateWorkType(tenantId, workTypeId, request.name(),
            request.hourlyRate(), request.costRate(), request.billable(), request.description()));
    }

    public record CreateWorkTypeRequest(String name,
                                       String code,
                                       BigDecimal hourlyRate,
                                       BigDecimal costRate,
                                       Boolean billable,
                                       String description) {
    }

    public record WorkTypeSummary(Long id, String name, String code,
                                 BigDecimal hourlyRate, BigDecimal costRate, boolean billable,
                                 String description) {
        static WorkTypeSummary from(WorkType workType) {
            return new WorkTypeSummary(
                workType.getId(),
                workType.getName(),
                workType.getCode(),
                workType.getHourlyRate(),
                workType.getCostRate(),
                workType.isBillable(),
                workType.getDescription()
            );
        }
    }
}