package com.erp.backend.portal;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.tenancy.TenantAddresses;

/**
 * The office's side of the portal: the website request form's settings (Asetukset > Kotisivun lomake
 * ja asiakasportaali) and a customer's portal link from the customer card.
 */
@RestController
@PreAuthorize("hasRole('OFFICE')")
public class PortalAdmin {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";

    public record FormSettings(boolean enabled, String formKey, String intro, List<String> services, String thanks, String formUrl, String portalUrl) {
    }

    public record FormInput(boolean enabled, String intro, List<String> services, String thanks) {
    }

    public record LinkInput(boolean send) {
    }

    private final RequestFormRepository forms;
    private final CustomerRepository customers;
    private final CustomerPortal portal;
    private final TenantAddresses addresses;
    private final AuditService audit;

    public PortalAdmin(RequestFormRepository forms, CustomerRepository customers, CustomerPortal portal, TenantAddresses addresses, AuditService audit) {
        this.forms = forms;
        this.customers = customers;
        this.portal = portal;
        this.addresses = addresses;
        this.audit = audit;
    }

    @GetMapping("/api/request-form")
    @Transactional
    public FormSettings settings(@AuthenticationPrincipal User user) {
        return view(user, formOf(user));
    }

    @PutMapping("/api/request-form")
    @Transactional
    public FormSettings save(@AuthenticationPrincipal User user, @RequestBody FormInput input) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Lomakkeen asetuksia muuttaa yrityksen omistaja.");
        PortalRows.Form form = formOf(user);
        List<String> services = input.services() == null ? List.of()
            : input.services().stream().map((s) -> CustomerPortal.text(s, 120)).filter((s) -> s != null).distinct().toList();
        if (services.size() > 30) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Palveluja voi olla enintään 30.");
        form.setEnabled(input.enabled());
        form.setIntro(CustomerPortal.text(input.intro(), 1000));
        form.setServices(services.isEmpty() ? null : String.join("\n", services));
        form.setThanks(CustomerPortal.text(input.thanks(), 1000));
        form.setUpdatedAt(Instant.now());
        forms.save(form);
        audit.record("request-form.update", "Tenant", user.getTenant().getId(), input.enabled() ? "päällä" : "pois");
        return view(user, form);
    }

    /** A new key: the old form address and portal sign-in page stop working (e.g. after spam). */
    @PostMapping("/api/request-form/new-key")
    @Transactional
    public FormSettings newKey(@AuthenticationPrincipal User user) {
        if (user.getRole() != Role.OWNER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Lomakkeen osoitteen vaihtaa yrityksen omistaja.");
        PortalRows.Form form = formOf(user);
        form.setFormKey(newKey());
        form.setUpdatedAt(Instant.now());
        return view(user, forms.save(form));
    }

    /** The customer's portal link; e-mailed to the customer when {@code send} (to the invoicing e-mail, else the general one). */
    @PostMapping("/api/customers/{customerId}/portal-link")
    @Transactional
    public Map<String, Object> link(@AuthenticationPrincipal User user, @PathVariable Long customerId, @RequestBody(required = false) LinkInput input) {
        var customer = customers.findByIdAndTenantId(customerId, user.getTenant().getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy."));
        boolean send = input != null && input.send();
        String to = customer.getInvoiceEmail() != null && !customer.getInvoiceEmail().isBlank() ? customer.getInvoiceEmail() : customer.getEmail();
        if (send && (to == null || to.isBlank())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole sähköpostiosoitetta.");
        String url = portal.createLink(customer, send ? to : null);
        audit.record("portal.link", "Customer", customerId, send ? "lähetetty " + to : "linkki luotu");
        return Map.of("url", url, "sent", send, "to", send ? to : "");
    }

    private PortalRows.Form formOf(User user) {
        Long tenantId = user.getTenant().getId();
        return forms.findByTenantId(tenantId).orElseGet(() -> {
            PortalRows.Form form = new PortalRows.Form();
            form.setTenantId(tenantId);
            form.setFormKey(newKey());
            form.setEnabled(false);
            form.setServices("Tarjouspyyntö\nHuolto tai korjaus\nAsennus\nMuu asia");
            return forms.save(form);
        });
    }

    private FormSettings view(User user, PortalRows.Form form) {
        String base = addresses.linkBase(user.getTenant());
        return new FormSettings(form.isEnabled(), form.getFormKey(), form.getIntro(), CustomerPortal.services(form), form.getThanks(),
            base + "/pyynto/?f=" + form.getFormKey(), base + "/asiakas/?f=" + form.getFormKey());
    }

    private static String newKey() {
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < 16; i++) key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return key.toString();
    }
}
