package com.erp.backend;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.CustomerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class CustomerServiceTest {

    @Autowired
    private CustomerService customerService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Test
    void shouldCreateCustomerAndKeepTenantScopedData() {
        Tenant tenant = new Tenant();
        tenant.setName("Customer Tenant");
        tenant.setSubdomain("customer-tenant");
        tenant = tenantRepository.save(tenant);

        Customer customer = customerService.createCustomer(tenant.getId(), "Nordic Build Oy", "hello@nordicbuild.fi", "Helsinki");

        assertThat(customer.getId()).isNotNull();
        assertThat(customer.getType()).isEqualTo(CustomerType.COMPANY);
        assertThat(customer.getStatus()).isEqualTo(CustomerStatus.ACTIVE);
        assertThat(customerRepository.findByTenantId(tenant.getId())).hasSize(1);
        assertThat(customerService.findById(tenant.getId(), customer.getId())).isPresent();
    }
}
