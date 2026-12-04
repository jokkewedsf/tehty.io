package com.erp.backend.repositories;

import com.erp.backend.entities.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {
    @Query("SELECT c FROM Customer c WHERE c.id = :id AND c.tenant.id = :tenantId")
    Optional<Customer> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId ORDER BY c.name")
    List<Customer> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND LOWER(c.name) LIKE LOWER(CONCAT('%', :search, '%'))")
    List<Customer> searchByName(@Param("tenantId") Long tenantId, @Param("search") String search);
}
