package com.erp.backend.gdpr;

import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.platform.PlatformService;

/** Data protection (GDPR): company export and deletion for the owner, a personal export for everyone. */
@RestController
public class PrivacyController {

    private final CompanyExport companyExport;
    private final PersonalExport personalExport;
    private final PlatformService platform;

    public PrivacyController(CompanyExport companyExport, PersonalExport personalExport, PlatformService platform) {
        this.companyExport = companyExport;
        this.personalExport = personalExport;
        this.platform = platform;
    }

    @GetMapping({"/api/admin/company/export", "/api/v1/admin/company/export"})
    public ResponseEntity<byte[]> exportCompany(@AuthenticationPrincipal User user) {
        CompanyExport.Export export = companyExport.export(user);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(export.fileName()).build().toString())
            .contentType(MediaType.parseMediaType("application/zip"))
            .body(export.zip());
    }

    public record DeleteRequest(String confirmName) {
    }

    @PostMapping({"/api/admin/company/delete", "/api/v1/admin/company/delete"})
    public Map<String, Object> deleteCompany(@AuthenticationPrincipal User user, @RequestBody DeleteRequest request) {
        if (user.getRole() != Role.OWNER || user.isViaApiKey()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Yrityksen voi poistaa vain omistaja.");
        if (user.getTenant().isDemo()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Demoyritys poistuu itsestään vanhentuessaan.");
        var tenant = platform.deleteByOwner(user.getTenant().getId(), request == null ? null : request.confirmName(), user.getEmail());
        return Map.of("deleted", true, "restorableUntil", tenant.getDeletedAt().plus(java.time.Duration.ofDays(30)).toString());
    }

    @GetMapping({"/api/me/export", "/api/v1/me/export"})
    public ResponseEntity<Map<String, Object>> exportMe(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("omat-tiedot.json").build().toString())
            .body(personalExport.export(user));
    }
}
