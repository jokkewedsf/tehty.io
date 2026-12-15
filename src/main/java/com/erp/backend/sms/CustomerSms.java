package com.erp.backend.sms;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.settings.CompanySettingsService;
import com.erp.backend.tenancy.TenantScope;

/** The messages customers get: "on the way" from the job card, and a reminder the evening before a visit. */
@Service
public class CustomerSms {

    static final ZoneId ZONE = ZoneId.of("Europe/Helsinki");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("H.mm");

    private final SmsOutbox outbox;
    private final ProjectRepository projects;
    private final TenantRepository tenants;
    private final CompanySettingsService settings;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    public CustomerSms(SmsOutbox outbox, ProjectRepository projects, TenantRepository tenants, CompanySettingsService settings, JdbcTemplate jdbc, AuditService audit,
                       org.springframework.transaction.PlatformTransactionManager transactions) {
        this.tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        this.outbox = outbox;
        this.projects = projects;
        this.tenants = tenants;
        this.settings = settings;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** "On the way": the technician on the job, or the office, tells the customer when they arrive. */
    @Transactional
    public String arrival(User user, long projectId, int minutes) {
        Project project = projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        if (!user.getRole().actsForOthers() && !user.getId().equals(project.getTechnicianId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Saapumisviestin lähettää työn asentaja tai toimisto.");
        }
        if (user.getTenant().isDemo()) throw new IllegalStateException("Demoyritys ei lähetä tekstiviestejä.");
        if (minutes < 1 || minutes > 240) throw new IllegalArgumentException("Arvioitu aika 1–240 minuuttia.");
        String phone = customerPhone(project);
        Tenant tenant = user.getTenant();
        String body = "Hei! " + tenant.getName() + ": " + user.getFirstName() + " saapuu kohteeseen noin " + minutes + " minuutin kuluttua."
            + (tenant.getPhone() != null ? " Kysyttävää: " + tenant.getPhone() : "");
        outbox.queue(tenant, projectId, null, phone, body, "ARRIVAL");
        audit.record("sms.arrival", "Project", projectId, minutes + " min");
        return body;
    }

    /** At 17.00 every day: tomorrow's visits get a reminder, for companies that turned reminders on. */
    @Scheduled(cron = "${app.sms.reminder-cron:0 0 17 * * *}", zone = "Europe/Helsinki")
    public int sendReminders() {
        LocalDate tomorrow = LocalDate.now(ZONE).plusDays(1);
        int queued = 0;
        for (Tenant tenant : TenantScope.asSystem(tenants::findAll)) {
            if (tenant.getStatus() != Tenant.Status.ACTIVE || tenant.isDemo()) continue;
            if (!settings.get(tenant.getId()).sms().dayBeforeReminder()) continue;
            Integer n = TenantScope.callAs(TenantScope.tenant(tenant.getId()), () -> tx.execute((status) -> remindersFor(tenant, tomorrow)));
            queued += n == null ? 0 : n;
        }
        return queued;
    }

    int remindersFor(Tenant tenant, LocalDate day) {
        int queued = 0;
        List<Project> visits = projects.findByTenantId(tenant.getId()).stream()
            .filter((p) -> p.getScheduledStart() != null && p.getScheduledStart().toLocalDate().equals(day))
            .toList();
        for (Project p : visits) {
            String phone;
            try {
                phone = customerPhone(p);
            } catch (IllegalArgumentException e) {
                continue;
            }
            LocalDateTime at = p.getScheduledStart();
            String weekday = at.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.forLanguageTag("fi"));
            String body = "Muistutus: " + tenant.getName() + " tulee huomenna " + weekday + "na klo " + at.format(HHMM)
                + (p.getSiteAddress() != null && !p.getSiteAddress().isBlank() ? " osoitteeseen " + p.getSiteAddress() : "") + "."
                + (tenant.getPhone() != null ? " Siirrot ja peruutukset: " + tenant.getPhone() : "");
            try {
                if (outbox.queue(tenant, p.getId(), "reminder-" + p.getId() + "-" + day, phone, body, "REMINDER")) queued++;
            } catch (IllegalArgumentException e) {
                // Not a mobile number: no reminder.
            }
        }
        return queued;
    }

    /** Messages sent about one job, newest first. */
    public List<Map<String, Object>> history(User user, long projectId) {
        projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        return jdbc.queryForList("select id, to_number, body, purpose, status, last_error, created_at, sent_at from sms_outbox "
            + "where tenant_id = ? and project_id = ? order by id desc limit 50", user.getTenant().getId(), projectId).stream().map((row) -> {
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                row.forEach((k, v) -> out.put(k.toLowerCase(Locale.ROOT), v instanceof java.sql.Timestamp ts ? ts.toInstant().toString() : v));
                return out;
            }).toList();
    }

    private static String customerPhone(Project project) {
        String phone = project.getCustomer() != null ? project.getCustomer().getPhone() : null;
        if (phone == null || phone.isBlank()) throw new IllegalArgumentException("Asiakkaalla ei ole puhelinnumeroa. Lisää se asiakaskorttiin.");
        return phone;
    }
}
