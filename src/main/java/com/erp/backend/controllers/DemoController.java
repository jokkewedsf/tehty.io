package com.erp.backend.controllers;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.demo.DemoPersonalizer;
import com.erp.backend.demo.DemoService;
import com.erp.backend.entities.Tenant;
import com.erp.backend.seed.SeedTemplates;
import com.erp.backend.tenancy.TenantAddresses;

/** Sales demos, managed by platform admins (/api/platform/** in SecurityConfig). */
@RestController
public class DemoController {

    private final DemoService demos;
    private final SeedTemplates templates;
    private final TenantAddresses addresses;

    public DemoController(DemoService demos, SeedTemplates templates, TenantAddresses addresses) {
        this.demos = demos;
        this.templates = templates;
        this.addresses = addresses;
    }

    @GetMapping("/api/platform/demos/industries")
    public List<Industry> industries() {
        return templates.industries().stream().map(code -> new Industry(code, SeedTemplates.INDUSTRIES.get(code))).toList();
    }

    /** Creates a demo company from an industry template, optionally made to look like the prospect's company. */
    @PostMapping("/api/platform/demos")
    public ResponseEntity<Demo> create(@RequestBody NewDemo request) {
        DemoService.Created created = demos.create(new DemoService.Request(request.industry(),
            new DemoPersonalizer.CompanyInfo(request.companyName(), request.businessId(), request.logoDataUrl(), request.city(),
                request.services(), request.sampleCustomers(), request.priceLevel()),
            request.days()));
        return ResponseEntity.status(HttpStatus.CREATED).body(demo(created.tenant(), created.shareLink()));
    }

    @PostMapping("/api/platform/demos/{id}/share-link")
    public Map<String, String> shareLink(@PathVariable long id) {
        return Map.of("shareLink", demos.newShareLink(id));
    }

    @PostMapping("/api/platform/demos/{id}/reset")
    public ResponseEntity<Void> reset(@PathVariable long id) {
        demos.reset(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/platform/demos/{id}/extend")
    public Demo extend(@PathVariable long id, @RequestBody ExtendRequest request) {
        return demo(demos.extend(id, request.days() == null ? DemoService.DEFAULT_DAYS : request.days()), null);
    }

    @DeleteMapping("/api/platform/demos/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        demos.delete(id);
        return ResponseEntity.noContent().build();
    }

    private Demo demo(Tenant tenant, String shareLink) {
        return new Demo(tenant.getId(), tenant.getName(), tenant.getDemoIndustry(), addresses.urlFor(tenant), tenant.getDemoExpiresAt(), shareLink);
    }

    public record Industry(String code, String name) {
    }

    /** priceLevel: LOW, NORMAL or HIGH. days: how long the demo stays, default 14, at most 90. */
    public record NewDemo(String industry, Integer days, String companyName, String businessId, String logoDataUrl, String city,
                          List<String> services, List<String> sampleCustomers, String priceLevel) {
    }

    public record ExtendRequest(Integer days) {
    }

    /** {@code shareLink} only when just created; it is not stored. */
    public record Demo(Long tenantId, String name, String industry, String url, Instant expiresAt, String shareLink) {
    }
}
