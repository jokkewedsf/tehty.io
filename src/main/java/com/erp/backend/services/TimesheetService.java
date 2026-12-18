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

    /** Field-injected so the constructor stays as it was. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;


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

    /** Hours in a date range: everyone's, or only one user's when userId is given. */
    @Transactional(readOnly = true)
    public List<TimesheetEntry> findInRange(Long tenantId, LocalDate from, LocalDate to, Long userId) {
        if (from == null || to == null) throw new IllegalArgumentException("Anna aikaväli");
        if (to.isBefore(from)) throw new IllegalArgumentException("Aikavälin loppu on ennen alkua");
        if (from.plusDays(92).isBefore(to)) throw new IllegalArgumentException("Aikaväli saa olla enintään kolme kuukautta");
        return timesheetRepository.findByTenantAndDateRange(tenantId, from, to).stream()
            .filter(entry -> userId == null || entry.getUser().getId().equals(userId))
            .toList();
    }

    /** Approves submitted hours. Returns how many changed. */
    @Transactional
    public int approve(Long tenantId, List<Long> entryIds) {
        int changed = 0;
        for (Long id : entryIds == null ? List.<Long>of() : entryIds) {
            TimesheetEntry entry = timesheetRepository.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Tuntikirjausta ei löydy"));
            if (entry.getStatus() == TimesheetStatus.SUBMITTED || entry.getStatus() == TimesheetStatus.DRAFT) {
                entry.setStatus(TimesheetStatus.APPROVED);
                entry.setUpdatedAt(LocalDateTime.now());
                changed++;
            }
        }
        return changed;
    }

    @Transactional(readOnly = true)
    public List<TimesheetEntry> findByProject(Long tenantId, Long projectId) {
        projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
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
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        User user = userRepository.findByIdAndTenantId(userId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Käyttäjää ei löydy"));
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        WorkType workType = workTypeRepository.findByIdAndTenantId(workTypeId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työlajia ei löydy"));
        // Työlajien rajaus: the job may allow only some work types.
        var allowed = com.erp.backend.jobs.ProjectDetails.allowed(project);
        if (!allowed.isEmpty() && !allowed.contains(workType.getId())) {
            throw new IllegalArgumentException("Työlle ei voi kirjata työlajia " + workType.getName() + ". Sallitut työlajit näkyvät työn tiedoissa.");
        }

        // The company's time-entry rules (Asetukset > Työaika).
        var rules = companySettings == null ? com.erp.backend.settings.CompanySettings.defaults().time() : companySettings.get(tenantId).time();
        if (rules.requireDescription() && (description == null || description.isBlank())) {
            throw new IllegalArgumentException("Kirjoita kuvaus tehdystä työstä");
        }
        long spanMinutes = java.time.Duration.between(startTime, endTime).toMinutes();
        BigDecimal breaks = breakMinutes == null ? BigDecimal.ZERO : breakMinutes.max(BigDecimal.ZERO);
        // A working day over six hours needs a break (Työaikalaki); with the rule on, the lunch break is added when none is given.
        if (rules.autoLunch() && breaks.signum() == 0 && spanMinutes > 360) breaks = BigDecimal.valueOf(rules.lunchMinutes());
        BigDecimal totalMinutes = BigDecimal.valueOf(spanMinutes).subtract(breaks);
        if (totalMinutes.signum() <= 0) {
            throw new IllegalArgumentException("Lopetusajan pitää olla aloituksen jälkeen ja tauon mahtua työaikaan");
        }
        if (rules.roundingMinutes() > 0) {
            BigDecimal step = BigDecimal.valueOf(rules.roundingMinutes());
            totalMinutes = totalMinutes.divide(step, 0, RoundingMode.HALF_UP).multiply(step).max(step);
        }
        if (rules.preventOverlap()) {
            LocalDate day = workDate == null ? LocalDate.now() : workDate;
            for (TimesheetEntry other : timesheetRepository.findByTenantAndDateRange(tenantId, day, day)) {
                if (other.getUser() == null || !other.getUser().getId().equals(userId) || other.getStartTime() == null || other.getEndTime() == null) continue;
                if (startTime.isBefore(other.getEndTime()) && endTime.isAfter(other.getStartTime())) {
                    throw new IllegalArgumentException("Aika menee päällekkäin kirjauksen " + other.getStartTime() + "–" + other.getEndTime() + " kanssa");
                }
            }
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