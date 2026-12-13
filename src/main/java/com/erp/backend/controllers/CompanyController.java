package com.erp.backend.controllers;

import com.erp.backend.services.AuditService;
import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.Tenant;
import com.erp.backend.services.CompanyService;
import com.erp.backend.services.FinnishIban;
import org.springframework.web.bind.annotation.*;

/** Everyone in the company can read its details; only admins change them (/api/admin/**). */
@RestController
public class CompanyController {

    private final CompanyService companyService;
    private final CurrentTenant currentTenant;

    private final AuditService audit;

    public CompanyController(CompanyService companyService, CurrentTenant currentTenant, AuditService audit) {
        this.companyService = companyService;
        this.currentTenant = currentTenant;
        this.audit = audit;
    }

    @GetMapping("/api/company")
    public CompanyResponse get() {
        return CompanyResponse.from(companyService.get(currentTenant.requireUser().getTenant().getId()));
    }

    @PutMapping("/api/admin/company")
    public CompanyResponse update(@RequestBody CompanyService.CompanyDetails details) {
        Tenant updated = companyService.update(currentTenant.requireUser().getTenant().getId(), details);
        audit.record("company.updated", "Tenant", updated.getId(), null);
        return CompanyResponse.from(updated);
    }

    public record CompanyResponse(String name, String businessId, String streetAddress, String postalCode, String city,
                                  String address, String email, String phone, String iban, String bic,
                                  int paymentTermDays, String paymentTerms, String logoDataUrl) {
        public static CompanyResponse from(Tenant tenant) {
            return new CompanyResponse(tenant.getName(), tenant.getBusinessId(), tenant.getStreetAddress(),
                tenant.getPostalCode(), tenant.getCity(), tenant.postalAddress(), tenant.getEmail(), tenant.getPhone(),
                FinnishIban.format(tenant.getIban()), tenant.getBic(), tenant.getPaymentTermDays(),
                CompanyService.paymentTerms(tenant.getPaymentTermDays()), tenant.getLogoDataUrl());
        }
    }
}
