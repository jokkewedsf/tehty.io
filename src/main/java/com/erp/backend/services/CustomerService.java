package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final TenantRepository tenantRepository;

    public CustomerService(CustomerRepository customerRepository, TenantRepository tenantRepository) {
        this.customerRepository = customerRepository;
        this.tenantRepository = tenantRepository;
    }

    @Transactional(readOnly = true)
    public List<Customer> findAllByTenant(Long tenantId) {
        return customerRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<Customer> findById(Long tenantId, Long customerId) {
        return customerRepository.findByIdAndTenantId(customerId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<Customer> searchByName(Long tenantId, String searchTerm) {
        if (searchTerm == null || searchTerm.isBlank()) {
            return findAllByTenant(tenantId);
        }
        return customerRepository.searchByName(tenantId, searchTerm.trim());
    }

    @Transactional
    public Customer createCustomer(Long tenantId, String name, String email, String city) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));

        String normalizedName = name == null || name.isBlank() ? "Nimeämätön asiakas" : name.trim();
        String normalizedEmail = email == null || email.isBlank() ? null : email.trim();
        String normalizedCity = city == null || city.isBlank() ? null : city.trim();

        Customer customer = new Customer();
        customer.setTenant(tenant);
        customer.setName(normalizedName);
        customer.setEmail(normalizedEmail);
        customer.setCity(normalizedCity);
        customer.setType(CustomerType.COMPANY);
        customer.setStatus(CustomerStatus.ACTIVE);
        customer.setCreatedAt(LocalDateTime.now());
        customer.setUpdatedAt(LocalDateTime.now());

        return customerRepository.save(customer);
    }

    @Transactional
    public Customer updateCustomer(Long tenantId, Long customerId, String name, String email, String phone,
                                   String city, String address, String businessId, String type) {
        Customer customer = findById(tenantId, customerId)
            .orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
        if (name != null && !name.isBlank()) customer.setName(name.trim());
        customer.setEmail(blankToNull(email));
        customer.setPhone(blankToNull(phone));
        customer.setCity(blankToNull(city));
        customer.setAddress(blankToNull(address));
        customer.setBusinessId(blankToNull(businessId));
        if (type != null && !type.isBlank()) customer.setType(CustomerType.valueOf(type.trim().toUpperCase()));
        customer.setUpdatedAt(LocalDateTime.now());
        return customerRepository.save(customer);
    }

    /** E-invoice address (OVT 0037… or IBAN form) and operator code; empty clears them. */
    @Transactional
    public Customer setEinvoice(Long tenantId, Long customerId, String address, String operator) {
        Customer customer = findById(tenantId, customerId).orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
        String a = blankToNull(address == null ? null : address.replace(" ", ""));
        String o = blankToNull(operator == null ? null : operator.replace(" ", ""));
        if (a != null && !a.matches("[A-Za-z0-9]{4,40}")) throw new IllegalArgumentException("Verkkolaskuosoite ei kelpaa");
        if (o != null && !o.matches("[A-Za-z0-9]{4,40}")) throw new IllegalArgumentException("Välittäjän tunnus ei kelpaa");
        customer.setEinvoiceAddress(a == null ? null : a.toUpperCase());
        customer.setEinvoiceOperator(o == null ? null : o.toUpperCase());
        customer.setUpdatedAt(LocalDateTime.now());
        return customerRepository.save(customer);
    }

    /** The customer card's other fields; null leaves a field as it is, an empty text clears it. */
    public record Details(String postalCode, String deliveryAddress, String deliveryPostalCode, String deliveryCity, String country,
                          String invoiceDelivery, Integer paymentTermDays, String invoiceLanguage, java.math.BigDecimal purchaseMarginPercent, String notes) {
    }

    @Transactional
    public Customer setDetails(Long tenantId, Long customerId, Details d) {
        Customer customer = findById(tenantId, customerId).orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
        if (d.postalCode() != null) customer.setPostalCode(postalCode(d.postalCode()));
        if (d.deliveryAddress() != null) customer.setDeliveryAddress(limit(blankToNull(d.deliveryAddress()), 500));
        if (d.deliveryPostalCode() != null) customer.setDeliveryPostalCode(postalCode(d.deliveryPostalCode()));
        if (d.deliveryCity() != null) customer.setDeliveryCity(limit(blankToNull(d.deliveryCity()), 100));
        if (d.country() != null) {
            String c = blankToNull(d.country());
            if (c != null && !c.matches("[A-Za-z]{2}")) throw new IllegalArgumentException("Maa annetaan kahdella kirjaimella, esim. FI");
            customer.setCountry(c == null ? null : c.toUpperCase());
        }
        if (d.invoiceDelivery() != null) {
            String v = blankToNull(d.invoiceDelivery());
            if (v != null && !java.util.Set.of("EMAIL", "EINVOICE", "PAPER").contains(v.toUpperCase())) throw new IllegalArgumentException("Lähetystapa ei kelpaa");
            customer.setInvoiceDelivery(v == null ? null : v.toUpperCase());
        }
        if (d.paymentTermDays() != null) {
            if (d.paymentTermDays() < 0) customer.setPaymentTermDays(null);
            else if (d.paymentTermDays() > 120) throw new IllegalArgumentException("Maksuehto voi olla enintään 120 päivää");
            else customer.setPaymentTermDays(d.paymentTermDays());
        }
        if (d.invoiceLanguage() != null) {
            String v = blankToNull(d.invoiceLanguage());
            if (v != null && !java.util.Set.of("fi", "sv", "en").contains(v.toLowerCase())) throw new IllegalArgumentException("Kieli on fi, sv tai en");
            customer.setInvoiceLanguage(v == null ? null : v.toLowerCase());
        }
        if (d.purchaseMarginPercent() != null) {
            java.math.BigDecimal m = d.purchaseMarginPercent();
            if (m.signum() < 0) customer.setPurchaseMarginPercent(null);
            else if (m.compareTo(java.math.BigDecimal.valueOf(500)) > 0) throw new IllegalArgumentException("Katteen on oltava 0–500 %");
            else customer.setPurchaseMarginPercent(m.setScale(2, java.math.RoundingMode.HALF_UP));
        }
        if (d.notes() != null) customer.setNotes(limit(blankToNull(d.notes()), 2000));
        customer.setUpdatedAt(LocalDateTime.now());
        return customerRepository.save(customer);
    }

    /** The billing profile (Jobi's customer form): null leaves a field as it is, an empty text clears it. */
    public record Billing(String billingAttention, String billingAddress2, String deliveryAttention, String deliveryAddress2, String deliveryCountry,
                          String invoiceEmail, String einvoiceOperatorName, String accountingId, String organisationId, String vatMode,
                          Boolean unitPricesWithVat, String priceAdjustment, String deliveryMethod, String deliveryTerms, String marginMethod) {
        public static Billing of(Customer c) {
            return new Billing(c.getBillingAttention(), c.getBillingAddress2(), c.getDeliveryAttention(), c.getDeliveryAddress2(), c.getDeliveryCountry(),
                c.getInvoiceEmail(), c.getEinvoiceOperatorName(), c.getAccountingId(), c.getOrganisationId(), c.getVatMode(), c.getUnitPricesWithVat(),
                c.getPriceAdjustment(), c.getDeliveryMethod(), c.getDeliveryTerms(), c.getMarginMethod());
        }
    }

    @Transactional
    public Customer setBilling(Long tenantId, Long customerId, Billing b) {
        Customer c = findById(tenantId, customerId).orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
        if (b.billingAttention() != null) c.setBillingAttention(limit(blankToNull(b.billingAttention()), 120));
        if (b.billingAddress2() != null) c.setBillingAddress2(limit(blankToNull(b.billingAddress2()), 200));
        if (b.deliveryAttention() != null) c.setDeliveryAttention(limit(blankToNull(b.deliveryAttention()), 120));
        if (b.deliveryAddress2() != null) c.setDeliveryAddress2(limit(blankToNull(b.deliveryAddress2()), 200));
        if (b.deliveryCountry() != null) {
            String v = blankToNull(b.deliveryCountry());
            if (v != null && !v.matches("[A-Za-z]{2}")) throw new IllegalArgumentException("Maa annetaan kahdella kirjaimella, esim. FI");
            c.setDeliveryCountry(v == null ? null : v.toUpperCase());
        }
        if (b.invoiceEmail() != null) {
            String v = blankToNull(b.invoiceEmail());
            if (v != null && (v.length() > 200 || !v.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))) throw new IllegalArgumentException("Laskutussähköposti ei kelpaa");
            c.setInvoiceEmail(v);
        }
        if (b.einvoiceOperatorName() != null) c.setEinvoiceOperatorName(limit(blankToNull(b.einvoiceOperatorName()), 100));
        if (b.accountingId() != null) c.setAccountingId(limit(blankToNull(b.accountingId()), 60));
        if (b.organisationId() != null) c.setOrganisationId(limit(blankToNull(b.organisationId()), 60));
        if (b.vatMode() != null) c.setVatMode(choice(b.vatMode(), java.util.Set.of("NORMAL", "REVERSE_CHARGE"), "ALV-käsittely ei kelpaa"));
        if (b.unitPricesWithVat() != null) c.setUnitPricesWithVat(b.unitPricesWithVat());
        if (b.priceAdjustment() != null) c.setPriceAdjustment(choice(b.priceAdjustment(), java.util.Set.of("DISCOUNT", "SURCHARGE"), "Hinnanmuutoksen esitystapa ei kelpaa"));
        if (b.deliveryMethod() != null) c.setDeliveryMethod(limit(blankToNull(b.deliveryMethod()), 60));
        if (b.deliveryTerms() != null) c.setDeliveryTerms(limit(blankToNull(b.deliveryTerms()), 60));
        if (b.marginMethod() != null) c.setMarginMethod(choice(b.marginMethod(), java.util.Set.of("MARKUP", "MARGIN"), "Katteen laskentatapa ei kelpaa"));
        c.setUpdatedAt(LocalDateTime.now());
        return customerRepository.save(c);
    }

    private String choice(String value, java.util.Set<String> allowed, String message) {
        String v = blankToNull(value);
        if (v == null) return null;
        if (!allowed.contains(v.toUpperCase())) throw new IllegalArgumentException(message);
        return v.toUpperCase();
    }

    private String postalCode(String value) {
        String v = blankToNull(value);
        if (v != null && !v.matches("[A-Za-z0-9 -]{3,10}")) throw new IllegalArgumentException("Postinumero ei kelpaa");
        return v;
    }

    private static String limit(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
