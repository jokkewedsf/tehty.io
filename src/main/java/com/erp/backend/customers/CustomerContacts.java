package com.erp.backend.customers;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.services.CustomerService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Yhteyshenkilöt on the customer card: the people at the customer to call or e-mail (the property
 * manager, the site foreman, the person who approves invoices). Field workers may add them; the office
 * removes them.
 */
@RestController
@RequestMapping("/api/customers/{customerId}/contacts")
@PreAuthorize("hasRole('TECHNICIAN')")
public class CustomerContacts {

    @Entity(name = "CustomerContact")
    @Table(name = "customer_contacts")
    @Getter
    @Setter
    public static class Row {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "customer_id", nullable = false)
        private Long customerId;
        @Column(nullable = false, length = 120)
        private String name;
        @Column(length = 80)
        private String role;
        @Column(length = 40)
        private String phone;
        @Column(length = 200)
        private String email;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
    }

    public record Input(String name, String role, String phone, String email) {
    }

    public record View(Long id, String name, String role, String phone, String email) {
        static View of(Row r) {
            return new View(r.getId(), r.getName(), r.getRole(), r.getPhone(), r.getEmail());
        }
    }

    private final CustomerContactRepository contacts;
    private final CustomerService customers;

    public CustomerContacts(CustomerContactRepository contacts, CustomerService customers) {
        this.contacts = contacts;
        this.customers = customers;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<View> list(@CompanyId Long tenantId, @PathVariable Long customerId) {
        customer(tenantId, customerId);
        return contacts.findByTenantIdAndCustomerIdOrderByNameAsc(tenantId, customerId).stream().map(View::of).toList();
    }

    @PostMapping
    @Transactional
    public View add(@CompanyId Long tenantId, @PathVariable Long customerId, @RequestBody Input input) {
        customer(tenantId, customerId);
        String name = clean(input.name(), 120);
        if (name == null) throw bad("Anna yhteyshenkilön nimi.");
        String email = clean(input.email(), 200);
        if (email != null && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw bad("Sähköposti ei kelpaa.");
        String phone = clean(input.phone(), 40);
        if (phone != null && !phone.matches("[+0-9 ()-]{5,40}")) throw bad("Puhelinnumero ei kelpaa.");
        if (contacts.findByTenantIdAndCustomerIdOrderByNameAsc(tenantId, customerId).size() >= 50) throw bad("Yhteyshenkilöitä voi olla enintään 50.");
        Row row = new Row();
        row.setTenantId(tenantId);
        row.setCustomerId(customerId);
        row.setName(name);
        row.setRole(clean(input.role(), 80));
        row.setPhone(phone);
        row.setEmail(email);
        return View.of(contacts.save(row));
    }

    @DeleteMapping("/{contactId}")
    @PreAuthorize("hasRole('OFFICE')")
    @Transactional
    public void remove(@CompanyId Long tenantId, @PathVariable Long customerId, @PathVariable Long contactId) {
        Row row = contacts.findById(contactId).filter((r) -> r.getTenantId().equals(tenantId) && r.getCustomerId().equals(customerId))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Yhteyshenkilöä ei löydy."));
        contacts.delete(row);
    }

    private void customer(Long tenantId, Long customerId) {
        if (customers.findById(tenantId, customerId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy.");
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
