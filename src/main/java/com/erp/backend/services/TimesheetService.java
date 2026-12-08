package com.erp.backend.services;

import com.erp.backend.entities.ProjectBudgetLine;
import com.erp.backend.entities.*;
import com.erp.backend.enums.TimesheetStatus;
import com.erp.backend.repositories.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

@Service
public class TimesheetService {

    private final TimesheetEntryRepository timesheetRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final WorkTypeRepository workTypeRepository;

    public TimesheetService(TimesheetEntryRepository timesheetRepository, TenantRepository tenantRepository,
                            UserRepository userRepository, ProjectRepository projectRepository,
                            WorkTypeRepository workTypeRepository) {
        this.timesheetRepository = timesheetRepository;
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.workTypeRepository = workTypeRepository;
    }

    @Transactional(readOnly = true)
    public List<TimesheetEntry> findByProject(Long tenantId, Long projectId) {
        projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Project not found for tenant: " + tenantId));
        return timesheetRepository.findByProjectAndTenant(projectId, tenantId);
    }

    @Transactional
    public TimesheetEntry create(Long tenantId, Long userId, Long projectId, Long workTypeId,
                                 LocalDate workDate, LocalTime startTime, LocalTime endTime,
                                 BigDecimal breakMinutes, String description) {
        return create(tenantId, userId, projectId, workTypeId, workDate, startTime, endTime, breakMinutes, description, null);
    }

    @Transactional
    public TimesheetEntry create(Long tenantId, Long userId, Long projectId, Long workTypeId,
                                 LocalDate workDate, LocalTime startTime, LocalTime endTime,
                                 BigDecimal breakMinutes, String description, ProjectBudgetLine budgetLine) {
        if (startTime == null || endTime == null) {
            throw new IllegalArgumentException("Anna alku- ja loppuaika");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));
        User user = userRepository.findByIdAndTenantId(userId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("User not found for tenant: " + tenantId));
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Project not found for tenant: " + tenantId));
        WorkType workType = workTypeRepository.findByIdAndTenantId(workTypeId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Work type not found for tenant: " + tenantId));

        BigDecimal breaks = breakMinutes == null ? BigDecimal.ZERO : breakMinutes.max(BigDecimal.ZERO);
        BigDecimal totalMinutes = BigDecimal.valueOf(java.time.Duration.between(startTime, endTime).toMinutes()).subtract(breaks);
        if (totalMinutes.signum() <= 0) {
            throw new IllegalArgumentException("End time must be after start time and break must fit the shift");
        }

        TimesheetEntry entry = new TimesheetEntry();
        entry.setTenant(tenant);
        entry.setUser(user);
        entry.setProject(project);
        entry.setWorkType(workType);
        entry.setWorkDate(workDate == null ? LocalDate.now() : workDate);
        entry.setStartTime(startTime);
        entry.setEndTime(endTime);
        entry.setBreakMinutes(breaks);
        entry.setTotalHours(totalMinutes.divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP));
        entry.setDescription(description);
        if (budgetLine != null && !budgetLine.getProject().getId().equals(project.getId())) {
            throw new IllegalArgumentException("Budjettirivi kuuluu toiseen työhön");
        }
        entry.setBudgetLine(budgetLine);
        entry.setStatus(TimesheetStatus.SUBMITTED);
        entry.setCreatedAt(LocalDateTime.now());
        entry.setUpdatedAt(LocalDateTime.now());
        return timesheetRepository.save(entry);
    }
}