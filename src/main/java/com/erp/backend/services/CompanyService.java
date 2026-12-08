package com.erp.backend.services;

import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/** The company's own details: what its quotes and invoices show as the seller. */
@Service
public class CompanyService {

    static final int MAX_PAYMENT_TERM_DAYS = 90;

    private final TenantRepository tenantRepository;

    public CompanyService(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @Transactional(readOnly = true)
    public Tenant get(Long tenantId) {
        return tenantRepository.findById(tenantId).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
    }

    @Transactional
    public Tenant update(Long tenantId, CompanyDetails details) {
        Tenant tenant = get(tenantId);

        String name = required(details.name(), "Yrityksen nimi puuttuu");
        tenantRepository.findByName(name)
            .filter(other -> !other.getId().equals(tenantId))
            .ifPresent(other -> { throw new IllegalStateException("Samanniminen yritys on jo rekisteröity"); });

        String businessId = required(details.businessId(), "Y-tunnus puuttuu");
        if (!FinnishBusinessId.isValid(businessId)) throw new IllegalArgumentException("Y-tunnus ei ole kelvollinen");

        String postalCode = optional(details.postalCode());
        if (postalCode != null && !postalCode.matches("\\d{5}")) {
            throw new IllegalArgumentException("Postinumerossa on oltava 5 numeroa");
        }

        String email = optional(details.email());
        if (email != null) email = AccountService.normalizeEmail(email);

        String iban = FinnishIban.compact(details.iban());
        if (iban != null && !FinnishIban.isValid(iban)) {
            throw new IllegalArgumentException("Tilinumero ei ole kelvollinen suomalainen IBAN");
        }

        String bic = optional(details.bic());
        if (bic != null) {
            bic = bic.toUpperCase(Locale.ROOT);
            if (!bic.matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?")) {
                throw new IllegalArgumentException("BIC-tunnus ei ole kelvollinen");
            }
        }

        int days = details.paymentTermDays() == null ? tenant.getPaymentTermDays() : details.paymentTermDays();
        if (days < 0 || days > MAX_PAYMENT_TERM_DAYS) {
            throw new IllegalArgumentException("Maksuehdon on oltava 0–" + MAX_PAYMENT_TERM_DAYS + " päivää");
        }

        tenant.setName(name);
        tenant.setBusinessId(businessId);
        tenant.setStreetAddress(optional(details.streetAddress()));
        tenant.setPostalCode(postalCode);
        tenant.setCity(optional(details.city()));
        tenant.setEmail(email);
        tenant.setPhone(optional(details.phone()));
        tenant.setIban(iban);
        tenant.setBic(bic);
        tenant.setPaymentTermDays(days);
        return tenant;
    }

    /** Payment terms as printed on quotes and invoices. */
    public static String paymentTerms(int days) {
        return days == 0 ? "Maksetaan heti" : days + " päivää netto";
    }

    private static String required(String value, String message) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(message);
        return value.trim();
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record CompanyDetails(String name, String businessId, String streetAddress, String postalCode, String city,
                                 String email, String phone, String iban, String bic, Integer paymentTermDays) {
    }
}
