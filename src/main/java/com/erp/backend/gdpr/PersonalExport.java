package com.erp.backend.gdpr;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.erp.backend.entities.User;
import com.erp.backend.services.AuditService;

/** A person's own data (GDPR art. 15): profile, hours, absences, expense claims and their log entries. Every user can download it. */
@Service
public class PersonalExport {

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public PersonalExport(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> export(User user) {
        Long id = user.getId();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("henkilo", Map.of("nimi", (user.getFirstName() + " " + user.getLastName()).strip(), "sahkoposti", user.getEmail(),
            "rooli", user.getRole().name(), "yritys", user.getTenant().getName()));
        out.put("tunnit", rows("select work_date, start_time, end_time, total_hours, description, status from timesheet_entries where user_id = ? order by work_date", id));
        out.put("poissaolot", rows("select kind, start_date, end_date, note, status from absences where user_id = ? order by start_date", id));
        out.put("kulukorvaukset", rows("select claim_date, kind, quantity, amount, description, route, status from expense_claims where user_id = ? order by claim_date", id));
        out.put("palkkatiedot", rows("select employee_number, hourly_wage, daily_hours, wage_group from employee_pay where user_id = ?", id));
        out.put("tapahtumaloki", rows("select created_at, action, entity_type, entity_id, details from audit_log where actor_user_id = ? order by created_at", id));
        audit.record("account.export", "User", id, null);
        return out;
    }

    private List<Map<String, Object>> rows(String sql, Long id) {
        try {
            return jdbc.queryForList(sql, id).stream().map((r) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                r.forEach((k, v) -> m.put(k.toLowerCase(), v == null ? null : v instanceof java.util.Date || v instanceof java.time.temporal.Temporal ? v.toString() : v));
                return m;
            }).toList();
        } catch (org.springframework.dao.DataAccessException e) {
            return List.of();
        }
    }
}
