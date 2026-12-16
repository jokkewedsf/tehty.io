package com.erp.backend.contracts;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CompanyId;

/** Kohteet (sites) for everyone at the company to read; sites and huoltosopimukset are kept by the office. */
@RestController
@PreAuthorize("hasRole('TECHNICIAN')")
public class ContractController {

    private final ServiceContracts contracts;

    public ContractController(ServiceContracts contracts) {
        this.contracts = contracts;
    }

    @GetMapping("/api/sites")
    public List<ServiceContracts.Site> sites(@CompanyId Long tenantId, @RequestParam(required = false) Long customerId) {
        return contracts.sites(tenantId, customerId);
    }

    @PostMapping("/api/customers/{customerId}/sites")
    @PreAuthorize("hasRole('OFFICE')")
    public ServiceContracts.Site addSite(@CompanyId Long tenantId, @PathVariable Long customerId, @RequestBody ServiceContracts.SiteInput input) {
        return contracts.addSite(tenantId, customerId, input);
    }

    @PutMapping("/api/sites/{siteId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ServiceContracts.Site updateSite(@CompanyId Long tenantId, @PathVariable Long siteId, @RequestBody ServiceContracts.SiteInput input) {
        return contracts.updateSite(tenantId, siteId, input);
    }

    @DeleteMapping("/api/sites/{siteId}")
    @PreAuthorize("hasRole('OFFICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSite(@CompanyId Long tenantId, @PathVariable Long siteId) {
        contracts.deleteSite(tenantId, siteId);
    }

    @GetMapping("/api/contracts")
    @PreAuthorize("hasRole('OFFICE')")
    public List<ServiceContracts.Contract> list(@CompanyId Long tenantId) {
        return contracts.contracts(tenantId);
    }

    @PostMapping("/api/contracts")
    @PreAuthorize("hasRole('OFFICE')")
    public ServiceContracts.Contract create(@CompanyId Long tenantId, @RequestBody ServiceContracts.ContractInput input) {
        return contracts.save(tenantId, null, input);
    }

    @PutMapping("/api/contracts/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    public ServiceContracts.Contract update(@CompanyId Long tenantId, @PathVariable Long id, @RequestBody ServiceContracts.ContractInput input) {
        return contracts.save(tenantId, id, input);
    }

    @DeleteMapping("/api/contracts/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@CompanyId Long tenantId, @PathVariable Long id) {
        contracts.delete(tenantId, id);
    }

    /** Luo seuraava käynti nyt: returns the new job's id and code. */
    @PostMapping("/api/contracts/{id}/visit")
    @PreAuthorize("hasRole('OFFICE')")
    public Map<String, Object> visitNow(@CompanyId Long tenantId, @PathVariable Long id) {
        var project = contracts.createNextVisit(tenantId, id);
        return Map.of("projectId", project.getId(), "code", project.getCode());
    }

    /** Runs today's due visits and fees for this company now, instead of waiting for the morning run. */
    @PostMapping("/api/contracts/run")
    @PreAuthorize("hasRole('OFFICE')")
    public Map<String, Object> runNow(@CompanyId Long tenantId) {
        return ServiceContracts.summary(contracts.generateDue(tenantId, LocalDate.now(ZoneId.of("Europe/Helsinki"))));
    }
}
