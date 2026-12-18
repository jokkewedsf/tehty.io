package com.erp.backend.customers;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerContactRepository extends JpaRepository<CustomerContacts.Row, Long> {
    List<CustomerContacts.Row> findByTenantIdAndCustomerIdOrderByNameAsc(Long tenantId, Long customerId);
}
