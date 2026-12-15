package com.erp.backend.onboarding;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;

/** Ylläpito > Käyttöönotto (platform admins only, by the /api/platform/** rule). */
@RestController
@RequestMapping("/api/platform/tenants/{id}/setup")
public class CustomerSetupController {

    private final CustomerSetup setup;
    private final CurrentTenant currentTenant;

    public CustomerSetupController(CustomerSetup setup, CurrentTenant currentTenant) {
        this.setup = setup;
        this.currentTenant = currentTenant;
    }

    @GetMapping
    public CustomerSetup.Setup current(@PathVariable long id) {
        return setup.current(id);
    }

    @PostMapping("/extract")
    public CustomerSetup.Setup extract(@PathVariable long id, @RequestBody Map<String, String> body) {
        return setup.extract(currentTenant.requireUser().getEmail(), id, body == null ? null : body.get("text"));
    }

    @GetMapping("/register")
    public CustomerSetup.Company register(@PathVariable long id, @RequestParam String businessId) {
        return setup.register(businessId);
    }

    @PostMapping
    public CustomerSetup.Result apply(@PathVariable long id, @RequestBody CustomerSetup.Setup body) {
        return setup.apply(currentTenant.requireUser().getEmail(), id, body);
    }
}
