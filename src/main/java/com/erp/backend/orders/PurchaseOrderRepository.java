package com.erp.backend.orders;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PurchaseOrderRepository extends JpaRepository<OrderRows.Order, Long> {
    List<OrderRows.Order> findByProjectIdOrderByCreatedAtDesc(Long projectId);

    List<OrderRows.Order> findByTenantIdOrderByCreatedAtDesc(Long tenantId);
}
