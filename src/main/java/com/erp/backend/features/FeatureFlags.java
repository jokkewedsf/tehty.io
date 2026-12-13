package com.erp.backend.features;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads and changes feature switches. Company overrides are tenant rows, so they follow RLS. */
@Service
public class FeatureFlags {

    private final JdbcTemplate jdbc;

    public FeatureFlags(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One switch as seen by the platform admin. {@code platformValue} is null when it uses the default. */
    public record Row(String key, String description, boolean defaultValue, Boolean platformValue, Boolean companyValue,
                      boolean effective) {
    }

    @Transactional(readOnly = true)
    public Map<String, Boolean> forTenant(Long tenantId) {
        Map<String, Boolean> result = new LinkedHashMap<>();
        rows(tenantId).forEach((row) -> result.put(row.key(), row.effective()));
        return result;
    }

    @Transactional(readOnly = true)
    public List<Row> rows(Long tenantId) {
        Map<String, Boolean> platform = new LinkedHashMap<>();
        jdbc.query("select flag_key, enabled from platform_feature_flags",
            (rs) -> { platform.put(rs.getString(1), rs.getBoolean(2)); });
        Map<String, Boolean> company = new LinkedHashMap<>();
        if (tenantId != null) {
            jdbc.query("select flag_key, enabled from tenant_feature_flags where tenant_id = ?",
                (rs) -> { company.put(rs.getString(1), rs.getBoolean(2)); }, tenantId);
        }
        return java.util.Arrays.stream(FeatureFlag.values()).map((flag) -> {
            Boolean platformValue = platform.get(flag.name());
            Boolean companyValue = company.get(flag.name());
            boolean effective = companyValue != null ? companyValue : platformValue != null ? platformValue : flag.defaultValue();
            return new Row(flag.name(), flag.description(), flag.defaultValue(), platformValue, companyValue, effective);
        }).toList();
    }

    /** Sets the platform-wide value; null goes back to the default. */
    @Transactional
    public void setPlatform(FeatureFlag flag, Boolean enabled) {
        jdbc.update("delete from platform_feature_flags where flag_key = ?", flag.name());
        if (enabled != null) {
            jdbc.update("insert into platform_feature_flags (flag_key, enabled, updated_at) values (?, ?, ?)",
                flag.name(), enabled, Timestamp.from(Instant.now()));
        }
    }

    /** Sets one company's value; null goes back to the platform value. */
    @Transactional
    public void setTenant(long tenantId, FeatureFlag flag, Boolean enabled) {
        jdbc.update("delete from tenant_feature_flags where tenant_id = ? and flag_key = ?", tenantId, flag.name());
        if (enabled != null) {
            jdbc.update("insert into tenant_feature_flags (tenant_id, flag_key, enabled, updated_at) values (?, ?, ?, ?)",
                tenantId, flag.name(), enabled, Timestamp.from(Instant.now()));
        }
    }
}
