package com.erp.backend.features;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.services.AuditService;

/** The switches as the app reads them, and how platform admins change them. */
@RestController
public class FeatureController {

    private final FeatureFlags flags;
    private final CurrentTenant currentTenant;
    private final AuditService audit;

    public FeatureController(FeatureFlags flags, CurrentTenant currentTenant, AuditService audit) {
        this.flags = flags;
        this.currentTenant = currentTenant;
        this.audit = audit;
    }

    /** The signed-in user's company's switches, as key → on/off. */
    @GetMapping("/api/features")
    public Map<String, Boolean> features() {
        return flags.forTenant(currentTenant.requireUser().getTenant().getId());
    }

    @GetMapping("/api/platform/features")
    public List<FeatureFlags.Row> platformFeatures() {
        return flags.rows(null);
    }

    @GetMapping("/api/platform/tenants/{id}/features")
    public List<FeatureFlags.Row> tenantFeatures(@PathVariable long id) {
        return flags.rows(id);
    }

    /** Body {"enabled": true|false|null}; null returns the switch to its default. */
    @PutMapping("/api/platform/features/{key}")
    public List<FeatureFlags.Row> setPlatform(@PathVariable String key, @RequestBody Setting setting) {
        FeatureFlag flag = FeatureFlag.parse(key);
        flags.setPlatform(flag, setting.enabled());
        audit.recordPlatform(null, "platform.feature_set", "FeatureFlag", flag.name(), "Kaikki yritykset: " + describe(setting.enabled()));
        return flags.rows(null);
    }

    @PutMapping("/api/platform/tenants/{id}/features/{key}")
    public List<FeatureFlags.Row> setTenant(@PathVariable long id, @PathVariable String key, @RequestBody Setting setting) {
        FeatureFlag flag = FeatureFlag.parse(key);
        flags.setTenant(id, flag, setting.enabled());
        audit.recordPlatform(id, "platform.feature_set", "FeatureFlag", flag.name(), "Tämä yritys: " + describe(setting.enabled()));
        return flags.rows(id);
    }

    private static String describe(Boolean enabled) {
        return enabled == null ? "oletus" : enabled ? "päällä" : "pois";
    }

    public record Setting(Boolean enabled) {
    }
}
