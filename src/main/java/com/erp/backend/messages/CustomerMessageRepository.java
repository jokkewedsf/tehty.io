package com.erp.backend.messages;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerMessageRepository extends JpaRepository<CustomerMessageRows, Long> {

    List<CustomerMessageRows> findByProjectIdAndTenantIdOrderByCreatedAtDesc(Long projectId, Long tenantId);
}
