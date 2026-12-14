package com.erp.backend.observability;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantScope;

/** Ylläpito > Seuranta: server errors grouped by cause, and requests per company (platform admins only). */
@RestController
@RequestMapping("/api/platform/monitoring")
public class MonitoringController {

    private final JdbcTemplate jdbc;
    private final Monitoring monitoring;
    private final AuditService audit;

    public MonitoringController(JdbcTemplate jdbc, Monitoring monitoring, AuditService audit) {
        this.jdbc = jdbc;
        this.monitoring = monitoring;
        this.audit = audit;
    }

    public record ErrorView(long id, Long tenantId, String company, String exception, String message, String location, String method, String path,
        String requestId, int occurrences, String firstSeen, String lastSeen, boolean resolved) {
    }

    public record CompanyUsage(long tenantId, String company, long requests, long apiRequests, long errors, long slowRequests, long averageMillis, String lastDay) {
    }

    public record DayUsage(String day, long requests, long apiRequests, long errors, long slowRequests) {
    }

    public record Overview(List<ErrorView> errors, List<CompanyUsage> companies, List<DayUsage> days, int openErrors) {
    }

    @GetMapping
    public Overview overview(@RequestParam(defaultValue = "30") int days, @RequestParam(defaultValue = "false") boolean resolved) {
        monitoring.flush();
        int span = Math.max(1, Math.min(days, 365));
        LocalDate from = LocalDate.now(Monitoring.ZONE).minusDays(span - 1L);
        return TenantScope.asSystem(() -> {
            List<ErrorView> errors = jdbc.query("select e.*, t.name as company from error_events e left join tenants t on t.id = e.tenant_id "
                + (resolved ? "" : "where e.resolved = false ") + "order by e.last_seen desc limit 200",
                (rs, i) -> new ErrorView(rs.getLong("id"), (Long) rs.getObject("tenant_id"), rs.getString("company"), rs.getString("exception"),
                    rs.getString("message"), rs.getString("location"), rs.getString("method"), rs.getString("path"), rs.getString("request_id"),
                    rs.getInt("occurrences"), rs.getTimestamp("first_seen").toInstant().toString(), rs.getTimestamp("last_seen").toInstant().toString(),
                    rs.getBoolean("resolved")));
            List<CompanyUsage> companies = jdbc.query("select u.tenant_id, t.name, sum(u.requests) r, sum(u.api_requests) a, sum(u.errors) e, sum(u.slow_requests) s, "
                + "sum(u.total_millis) m, max(u.usage_date) d from tenant_usage_daily u join tenants t on t.id = u.tenant_id where u.usage_date >= ? "
                + "group by u.tenant_id, t.name order by r desc", (rs, i) -> {
                    long r = rs.getLong("r");
                    return new CompanyUsage(rs.getLong("tenant_id"), rs.getString("name"), r, rs.getLong("a"), rs.getLong("e"), rs.getLong("s"),
                        r == 0 ? 0 : rs.getLong("m") / r, rs.getDate("d").toLocalDate().toString());
                }, from);
            List<DayUsage> series = jdbc.query("select usage_date, sum(requests) r, sum(api_requests) a, sum(errors) e, sum(slow_requests) s from tenant_usage_daily "
                + "where usage_date >= ? group by usage_date order by usage_date", (rs, i) -> new DayUsage(rs.getDate("usage_date").toLocalDate().toString(), rs.getLong("r"),
                    rs.getLong("a"), rs.getLong("e"), rs.getLong("s")), from);
            Integer open = jdbc.queryForObject("select count(*) from error_events where resolved = false", Integer.class);
            return new Overview(errors, companies, series, open == null ? 0 : open);
        });
    }

    @PostMapping("/errors/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable long id) {
        int changed = TenantScope.asSystem(() -> jdbc.update("update error_events set resolved = true where id = ?", id));
        if (changed == 0) throw new IllegalArgumentException("Virhettä ei löydy");
        audit.recordPlatform(null, "platform.error_resolved", "ErrorEvent", id, null);
        return Map.of("resolved", true);
    }
}
