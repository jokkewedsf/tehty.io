package com.erp.backend.ai;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * AI drafts for company users under /api/ai, and the platform admin's AI settings and usage under
 * /api/platform/ai (platform admins only, see SecurityConfig).
 */
@RestController
public class AiController {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final AiService ai;
    private final AiFeatures features;
    private final AiSettings settings;
    private final CurrentTenant currentTenant;
    private final TenantRepository tenants;
    private final AuditService audit;

    public AiController(AiService ai, AiFeatures features, AiSettings settings, CurrentTenant currentTenant, TenantRepository tenants,
                        AuditService audit) {
        this.ai = ai;
        this.features = features;
        this.settings = settings;
        this.currentTenant = currentTenant;
        this.tenants = tenants;
        this.audit = audit;
    }

    public record FeatureInfo(String key, String label, boolean enabled) {
    }

    public record StatusView(boolean available, String reason, BigDecimal usedEur, BigDecimal limitEur, int runsThisMonth,
                             List<FeatureInfo> features, AiCredits.Balance credits) {
    }

    /** Whether to show AI buttons, and which features this user can use. */
    @GetMapping("/api/ai/status")
    public StatusView status() {
        User user = currentTenant.requireUser();
        AiService.Status status = ai.status(user);
        List<FeatureInfo> list = Arrays.stream(AiFeature.values())
            .filter((f) -> f != AiFeature.DEMO_COMPANY && f != AiFeature.CUSTOMER_SETUP)
            .filter((f) -> !f.officeOnly() || user.getRole().seesOfficeData())
            .map((f) -> new FeatureInfo(f.name(), f.label(), settings.get(f).enabled())).toList();
        return new StatusView(status.available() && user.getRole() != com.erp.backend.enums.Role.READ_ONLY,
            user.getRole() == com.erp.backend.enums.Role.READ_ONLY ? "Lukuoikeudella tekoäly ei ole käytössä." : status.reason(),
            status.usedEur(), status.limitEur(), status.runsThisMonth(), list, status.credits());
    }

    /**
     * Runs a feature. Multipart: optional projectId, notes (typed or dictated text), params (JSON
     * object, for example {"formId": 3}) and up to six files (photos or PDF).
     */
    @PostMapping(value = "/api/ai/{feature}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AiService.Draft run(@PathVariable String feature, @RequestParam(required = false) Long projectId,
                               @RequestParam(required = false) String notes, @RequestParam(required = false) String params,
                               @RequestPart(name = "files", required = false) List<MultipartFile> files) {
        User user = currentTenant.requireUser();
        AiFeature f = parse(feature);
        if (f == AiFeature.DEMO_COMPANY || f == AiFeature.CUSTOMER_SETUP) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Toimintoa ei löydy.");
        if (notes != null && notes.length() > 20000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Teksti on liian pitkä (enintään 20 000 merkkiä).");
        List<AiProvider.Attachment> uploads = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (file.isEmpty()) continue;
                try {
                    uploads.add(new AiProvider.Attachment(file.getContentType() == null ? "" : file.getContentType(), file.getBytes()));
                } catch (IOException e) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedostoa ei voitu lukea.");
                }
            }
        }
        AiFeatures.checkAttachments(uploads);
        Map<String, Object> parsed;
        try {
            parsed = params == null || params.isBlank() ? Map.of() : JSON.readValue(params, new TypeReference<Map<String, Object>>() { });
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Parametrit eivät kelpaa.");
        }
        AiFeatures.Prepared prepared = features.prepare(user, f, projectId, parsed);
        return ai.run(user, f, projectId, prepared, notes, uploads);
    }

    public record Decision(String decision) {
    }

    @PostMapping("/api/ai/runs/{runId}/decision")
    public void decide(@PathVariable long runId, @RequestBody Decision decision) {
        ai.decide(currentTenant.requireUser(), runId, decision.decision());
    }

    @GetMapping("/api/ai/runs")
    public List<AiService.RunView> runs(@RequestParam(defaultValue = "100") int limit) {
        return ai.runs(currentTenant.requireUser(), limit);
    }

    // ---- Platform admin ----

    public record PlatformView(boolean configured, String provider, List<AiSettings.Effective> features, List<UsageRow> usage) {
    }

    public record UsageRow(Long tenantId, String companyName, int runs, BigDecimal costEur, BigDecimal limitEur, int accepted, int rejected) {
    }

    @GetMapping("/api/platform/ai")
    public PlatformView platform() {
        List<UsageRow> usage = ai.usageByCompany().stream().map((u) -> new UsageRow(u.tenantId(),
            u.tenantId() == null ? "Ylläpito (demot)" : tenants.findById(u.tenantId()).map(Tenant::getName).orElse("?"),
            u.runs(), u.costEur(), u.limitEur(), u.accepted(), u.rejected())).toList();
        return new PlatformView(ai.providerConfigured(), ai.providerName(), settings.all(), usage);
    }

    @PutMapping("/api/platform/ai/features/{feature}")
    public AiSettings.Effective changeFeature(@PathVariable String feature, @RequestBody AiSettings.Change change) {
        User admin = currentTenant.requireUser();
        AiFeature f = parse(feature);
        AiSettings.Effective result = settings.change(f, change, admin.getEmail());
        audit.recordPlatform(null, "AI_SETTINGS_CHANGED", "AiFeature", f.name(),
            "enabled=" + result.enabled() + " model=" + result.model() + " effort=" + result.effort() + " customPrompt=" + result.customPrompt());
        return result;
    }

    public record Limit(BigDecimal limitEur) {
    }

    /** Sets a company's monthly AI limit in euros; null goes back to the default. */
    @PutMapping("/api/platform/tenants/{tenantId}/ai-limit")
    public void setLimit(@PathVariable long tenantId, @RequestBody Limit limit) {
        if (limit.limitEur() != null && (limit.limitEur().signum() < 0 || limit.limitEur().compareTo(BigDecimal.valueOf(10000)) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kiintiön pitää olla 0–10 000 €.");
        }
        Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Yritystä ei löydy."));
        tenant.setAiMonthlyLimitEur(limit.limitEur());
        tenants.save(tenant);
        audit.recordPlatform(tenantId, "AI_LIMIT_CHANGED", "Tenant", tenantId, "limitEur=" + limit.limitEur());
    }

    public record CompanyText(String text) {
    }

    /** Demo from company info: returns settings for the new-demo form; the admin creates the demo. */
    @PostMapping("/api/platform/ai/demo-company")
    public AiService.Draft demoCompany(@RequestBody CompanyText body) {
        if (body.text() == null || body.text().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Liitä yrityksen tiedot.");
        if (body.text().length() > 30000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Teksti on liian pitkä.");
        return ai.runForPlatform(currentTenant.requireUser().getEmail(), AiFeature.DEMO_COMPANY, Map.of(), body.text());
    }

    @PostMapping("/api/platform/ai/runs/{runId}/decision")
    public void decidePlatform(@PathVariable long runId, @RequestBody Decision decision) {
        ai.decidePlatform(currentTenant.requireUser().getEmail(), runId, decision.decision());
    }

    private static AiFeature parse(String key) {
        try {
            return AiFeature.valueOf(key.toUpperCase().replace('-', '_'));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Toimintoa ei löydy.");
        }
    }
}
