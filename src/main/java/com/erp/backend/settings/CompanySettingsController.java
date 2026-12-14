package com.erp.backend.settings;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

@RestController
public class CompanySettingsController {

    private final CompanySettingsService settings;

    public CompanySettingsController(CompanySettingsService settings) {
        this.settings = settings;
    }

    /** Everyone in the company reads them (field workers need the time-entry rules and job status names). */
    @GetMapping("/api/company/settings")
    public CompanySettings get(@AuthenticationPrincipal User user) {
        return settings.get(user.getTenant().getId());
    }

    @PutMapping("/api/admin/company/settings")
    public CompanySettings update(@AuthenticationPrincipal User user, @RequestBody CompanySettings input) {
        return settings.update(user, input);
    }
}
