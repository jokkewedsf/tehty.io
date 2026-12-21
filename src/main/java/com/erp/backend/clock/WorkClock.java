package com.erp.backend.clock;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.entities.WorkType;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.erp.backend.services.TimesheetService;
import com.erp.backend.settings.CompanySettingsService;
import com.erp.backend.workforce.Workforce;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Työaikakello, as in Jobi: start the working time on a job and work type, switch to another (the
 * finished part becomes a time entry with its description), pause, and stop with a description and
 * the day's extras: lunch break, kilometres, expenses, daily allowance, meal allowance. The running
 * clock lives on the server, so it carries on from another phone or after the app is closed. The
 * entries go through the normal hour rules (rounding, required description, allowed work types).
 */
@RestController
@RequestMapping("/api/clock")
@PreAuthorize("hasRole('TECHNICIAN')")
public class WorkClock {

    static final ZoneId FINLAND = ZoneId.of("Europe/Helsinki");

    @Entity(name = "WorkClockRow")
    @Table(name = "work_clocks")
    @Getter
    @Setter
    public static class Row {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "user_id", nullable = false, unique = true)
        private Long userId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(name = "work_type_id", nullable = false)
        private Long workTypeId;
        @Column(name = "started_at", nullable = false)
        private Instant startedAt;
        @Column(name = "paused_minutes", nullable = false)
        private int pausedMinutes;
        @Column(name = "pause_started_at")
        private Instant pauseStartedAt;
        @Column(name = "reminded_at")
        private Instant remindedAt;
    }

    public record View(boolean running, Long projectId, String projectCode, String projectName, Long workTypeId, String workTypeName,
                       Instant startedAt, int pausedMinutes, Instant pausedSince) {
        static View idle() {
            return new View(false, null, null, null, null, null, null, 0, null);
        }
    }

    /**
     * Each action may carry {@code at}: when it happened on the phone. A phone without a connection
     * queues the action and sends it later, so the time is the one the person pressed the button.
     */
    public record Start(Long projectId, Long workTypeId, Instant at) {
    }

    public record At(Instant at) {
    }

    public record Switch(String description, Long projectId, Long workTypeId, Instant at) {
    }

    /** One extra on stopping: KM (quantity = km, route), DAILY_FULL, DAILY_PARTIAL, MEAL, RECEIPT or an own kind (amount). */
    public record Extra(String kind, BigDecimal quantity, BigDecimal amount, String description, String route, Boolean billable, BigDecimal billPrice) {
    }

    public record Stop(String description, Integer lunchMinutes, List<Extra> extras, Instant at) {
    }

    /** What stopping or switching saved: the time entry (null when under a minute) and the claims. */
    public record Result(Long timesheetId, BigDecimal hours, int claims, View clock) {
    }

    private final WorkClockRepository clocks;
    private final ProjectRepository projects;
    private final WorkTypeRepository workTypes;
    private final TimesheetService timesheets;
    private final Workforce workforce;
    private final CompanySettingsService settings;

    public WorkClock(WorkClockRepository clocks, ProjectRepository projects, WorkTypeRepository workTypes, TimesheetService timesheets,
                     Workforce workforce, CompanySettingsService settings) {
        this.clocks = clocks;
        this.projects = projects;
        this.workTypes = workTypes;
        this.timesheets = timesheets;
        this.workforce = workforce;
        this.settings = settings;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public View get(@AuthenticationPrincipal User user) {
        return clocks.findByTenantIdAndUserId(tenant(user), user.getId()).map(this::view).orElse(View.idle());
    }

    @PostMapping("/start")
    @Transactional
    public View start(@AuthenticationPrincipal User user, @RequestBody Start input) {
        if (clocks.findByTenantIdAndUserId(tenant(user), user.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Työaika on jo käynnissä. Vaihda kirjausta tai lopeta ensin.");
        }
        Row row = new Row();
        row.setTenantId(tenant(user));
        row.setUserId(user.getId());
        choose(user, row, input.projectId(), input.workTypeId());
        row.setStartedAt(when(input.at(), null));
        return view(clocks.save(row));
    }

    @PostMapping("/pause")
    @Transactional
    public View pause(@AuthenticationPrincipal User user, @RequestBody(required = false) At input) {
        Row row = running(user);
        if (row.getPauseStartedAt() == null) row.setPauseStartedAt(when(input == null ? null : input.at(), row.getStartedAt()));
        return view(clocks.save(row));
    }

    @PostMapping("/resume")
    @Transactional
    public View resume(@AuthenticationPrincipal User user, @RequestBody(required = false) At input) {
        Row row = running(user);
        endPause(row, when(input == null ? null : input.at(), row.getPauseStartedAt() == null ? row.getStartedAt() : row.getPauseStartedAt()));
        return view(clocks.save(row));
    }

    /** Vaihda kirjaus: the time so far becomes an entry with its description; the clock goes on with the new job and work type. */
    @PostMapping("/switch")
    @Transactional
    public Result switchTo(@AuthenticationPrincipal User user, @RequestBody Switch input) {
        Row row = running(user);
        if (blank(input.description())) throw bad("Kirjoita päättyvän kirjauksen kuvaus.");
        Instant at = when(input.at(), row.getStartedAt());
        // Check the new choice before saving anything.
        Row next = new Row();
        choose(user, next, input.projectId(), input.workTypeId());
        var saved = finish(user, row, at, input.description(), 0);
        row.setProjectId(next.getProjectId());
        row.setWorkTypeId(next.getWorkTypeId());
        row.setStartedAt(at);
        row.setPausedMinutes(0);
        row.setPauseStartedAt(null);
        return new Result(saved == null ? null : saved.getId(), saved == null ? BigDecimal.ZERO : saved.getTotalHours(), 0, view(clocks.save(row)));
    }

    /** Lopeta: the entry with its description, lunch break and the day's claims; the clock stops. */
    @PostMapping("/stop")
    @Transactional
    public Result stop(@AuthenticationPrincipal User user, @RequestBody Stop input) {
        Row row = running(user);
        if (blank(input.description())) throw bad("Kirjoita työn kuvaus.");
        int lunch = input.lunchMinutes() == null ? 0 : input.lunchMinutes();
        if (lunch < 0 || lunch > 180) throw bad("Ruokatauko 0–180 minuuttia.");
        Instant at = when(input.at(), row.getStartedAt());
        LocalDate day = ZonedDateTime.ofInstant(row.getStartedAt(), FINLAND).toLocalDate();
        var saved = finish(user, row, at, input.description(), lunch);
        int claims = 0;
        for (Extra extra : input.extras() == null ? List.<Extra>of() : input.extras()) {
            if (extra == null || blank(extra.kind())) continue;
            BigDecimal quantity = extra.quantity();
            if (quantity == null && !"KM".equals(extra.kind()) && extra.amount() == null) quantity = BigDecimal.ONE;
            workforce.addExpense(user, new Workforce.ExpenseInput(null, row.getProjectId(), day, extra.kind(), quantity, extra.amount(),
                trim(extra.description(), 500), trim(extra.route(), 300)));
            claims++;
            // Kilometres billed to the customer as well: an approved extra-work row on the job, km × price.
            if ("KM".equals(extra.kind()) && Boolean.TRUE.equals(extra.billable()) && quantity != null && quantity.signum() > 0) {
                BigDecimal price = extra.billPrice() == null ? BigDecimal.ZERO : extra.billPrice();
                if (price.signum() <= 0 || price.compareTo(BigDecimal.TEN) > 0) throw bad("Kilometrihinta asiakkaalle 0,01–10 €.");
                billKilometres(user, row.getProjectId(), quantity, price, trim(extra.route(), 300));
            }
        }
        clocks.delete(row);
        return new Result(saved == null ? null : saved.getId(), saved == null ? BigDecimal.ZERO : saved.getTotalHours(), claims, View.idle());
    }

    /** The time from start to now as an entry; past midnight it ends at 23.59 on the start day. Under a minute: nothing. */
    private com.erp.backend.entities.TimesheetEntry finish(User user, Row row, Instant at, String description, int lunchMinutes) {
        endPause(row, at);
        ZonedDateTime start = ZonedDateTime.ofInstant(row.getStartedAt(), FINLAND).truncatedTo(ChronoUnit.MINUTES);
        ZonedDateTime end = ZonedDateTime.ofInstant(at, FINLAND).truncatedTo(ChronoUnit.MINUTES);
        LocalTime endTime = end.toLocalDate().isAfter(start.toLocalDate()) ? LocalTime.of(23, 59) : end.toLocalTime();
        long minutes = Duration.between(start.toLocalTime(), endTime).toMinutes();
        int breaks = row.getPausedMinutes() + lunchMinutes;
        if (minutes <= 0) return null;
        // A lunch break longer than the work itself is not taken.
        if (breaks >= minutes) breaks = row.getPausedMinutes() >= minutes ? (int) minutes - 1 : row.getPausedMinutes();
        if (minutes - breaks <= 0) return null;
        return timesheets.create(tenant(user), user.getId(), row.getProjectId(), row.getWorkTypeId(), start.toLocalDate(),
            start.toLocalTime(), endTime, BigDecimal.valueOf(breaks), description.strip(), null);
    }

    private void choose(User user, Row row, Long projectId, Long workTypeId) {
        if (projectId == null) throw bad("Valitse projekti.");
        if (workTypeId == null) throw bad("Valitse työlaji.");
        Project project = projects.findByIdAndTenantId(projectId, tenant(user)).orElseThrow(() -> bad("Työtä ei löydy."));
        if (user.getRole() == com.erp.backend.enums.Role.TECHNICIAN && !settings.get(tenant(user)).permissions().techSeeAllJobs()
            && !user.getId().equals(project.getTechnicianId())) {
            throw bad("Työtä ei löydy.");
        }
        WorkType type = workTypes.findByIdAndTenantId(workTypeId, tenant(user)).orElseThrow(() -> bad("Työlajia ei löydy."));
        var allowed = com.erp.backend.jobs.ProjectDetails.allowed(project);
        if (!allowed.isEmpty() && !allowed.contains(type.getId())) throw bad("Työlle ei voi kirjata työlajia " + type.getName() + ".");
        row.setProjectId(project.getId());
        row.setWorkTypeId(type.getId());
    }

    private static void endPause(Row row, Instant at) {
        if (row.getPauseStartedAt() == null) return;
        row.setPausedMinutes(row.getPausedMinutes() + (int) Duration.between(row.getPauseStartedAt(), at).toMinutes());
        row.setPauseStartedAt(null);
    }

    private Row running(User user) {
        return clocks.findByTenantIdAndUserId(tenant(user), user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Työaika ei ole käynnissä."));
    }

    private View view(Row row) {
        Project project = projects.findByIdAndTenantId(row.getProjectId(), row.getTenantId()).orElse(null);
        WorkType type = workTypes.findByIdAndTenantId(row.getWorkTypeId(), row.getTenantId()).orElse(null);
        return new View(true, row.getProjectId(), project == null ? null : project.getCode(), project == null ? null : project.getName(),
            row.getWorkTypeId(), type == null ? null : type.getName(), row.getStartedAt(), row.getPausedMinutes(), row.getPauseStartedAt());
    }

    /** Now, to the second; a test may move it. */
    Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * The time of an action: the phone's time when it was queued offline (within two days, not in the
     * future, not before the clock's earlier step), else now.
     */
    Instant when(Instant at, Instant notBefore) {
        Instant now = now();
        if (at == null) return now;
        Instant t = at.truncatedTo(ChronoUnit.SECONDS);
        if (t.isAfter(now.plusSeconds(120)) || t.isBefore(now.minus(Duration.ofDays(2)))) throw bad("Tarkista laitteen kellonaika.");
        if (t.isAfter(now)) t = now;
        if (notBefore != null && t.isBefore(notBefore)) t = notBefore;
        return t;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.ExtraWorkRepository extraWorks;

    private void billKilometres(User user, Long projectId, BigDecimal km, BigDecimal price, String route) {
        Project project = projects.findByIdAndTenantId(projectId, tenant(user)).orElseThrow(() -> bad("Työtä ei löydy."));
        var work = new com.erp.backend.entities.ExtraWork();
        work.setTenant(project.getTenant());
        work.setProject(project);
        work.setTitle("Kilometrit " + km.stripTrailingZeros().toPlainString().replace('.', ',') + " km");
        work.setDescription(route);
        work.setAmount(km.multiply(price).setScale(2, java.math.RoundingMode.HALF_UP));
        work.setWorkSharePercent(0);
        work.setStatus(com.erp.backend.enums.ExtraWorkStatus.APPROVED);
        work.setDecisionName("Työaikakello");
        work.setDecidedAt(java.time.LocalDateTime.now());
        work.setCreatedBy(user);
        work.setCreatedAt(java.time.LocalDateTime.now());
        extraWorks.save(work);
    }


    private static Long tenant(User user) {
        return user.getTenant().getId();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String trim(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
