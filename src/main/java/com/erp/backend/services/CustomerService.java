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
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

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

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
