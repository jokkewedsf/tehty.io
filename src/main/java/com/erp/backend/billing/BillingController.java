package com.erp.backend.billing;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CurrentTenant;

/** The company's plan under /api/billing; the platform's billing report under /api/platform/billing. */
@RestController
public class BillingController {

    private final BillingService billing;
    private final CurrentTenant currentTenant;
    private final Plans plans;

    public BillingController(BillingService billing, CurrentTenant currentTenant, Plans plans) {
        this.billing = billing;
        this.currentTenant = currentTenant;
        this.plans = plans;
    }

    @GetMapping("/api/billing")
    public BillingService.Summary summary() {
        return billing.summary(currentTenant.requireUser());
    }

    public record Features(String plan, String label, boolean trialExpired, Instant trialEndsAt, List<String> features) {
    }

    /** For every signed-in user: which plan features are on, so the app can show "Pro" notices. */
    @GetMapping("/api/billing/features")
    public Features features() {
        var user = currentTenant.requireUser();
        Plans.State state = plans.of(user.getTenant());
        return new Features(state.plan().name(), state.label(), state.trialExpired(), state.trialEndsAt(),
            java.util.Arrays.stream(Plan.Feature.values()).filter(state::has).map(Plan.Feature::name).toList());
    }

    public record PlanChange(String plan, String interval) {
    }

    @PutMapping("/api/billing/plan")
    public BillingService.Summary changePlan(@RequestBody PlanChange change) {
        return billing.changePlan(currentTenant.requireUser(), change.plan(), change.interval());
    }

    @PostMapping("/api/billing/ai-packs")
    public BillingService.Summary buyPack() {
        return billing.buyAiPack(currentTenant.requireUser());
    }

    public record Topup(boolean enabled, BigDecimal ceilingEur) {
    }

    @PutMapping("/api/billing/ai-topup")
    public BillingService.Summary topup(@RequestBody Topup topup) {
        return billing.setTopup(currentTenant.requireUser(), topup.enabled(), topup.ceilingEur());
    }

    public record PlatformPlan(String plan, Instant trialEndsAt) {
    }

    @PutMapping("/api/platform/tenants/{tenantId}/plan")
    public void setPlan(@PathVariable long tenantId, @RequestBody PlatformPlan body) {
        billing.setPlanByPlatform(tenantId, body.plan(), body.trialEndsAt());
    }

    @GetMapping("/api/platform/billing")
    public List<BillingService.CompanyMonth> month(@RequestParam(required = false) String month) {
        return billing.month(parse(month));
    }

    @GetMapping("/api/platform/billing.csv")
    public ResponseEntity<byte[]> csv(@RequestParam(required = false) String month) {
        YearMonth m = parse(month);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"laskutus-" + m + ".csv\"")
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(BillingService.csv(billing.month(m)).getBytes(StandardCharsets.UTF_8));
    }

    private static YearMonth parse(String month) {
        if (month == null || month.isBlank()) return YearMonth.now(ZoneId.of("Europe/Helsinki"));
        try {
            return YearMonth.parse(month);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kuukausi muodossa VVVV-KK.");
        }
    }
}
