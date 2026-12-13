package com.erp.backend.repositories;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.erp.backend.entities.TenantDomain;

public interface TenantDomainRepository extends JpaRepository<TenantDomain, Long> {

    @EntityGraph(attributePaths = "tenant")
    Optional<TenantDomain> findByDomain(String domain);

    boolean existsByDomain(String domain);

    List<TenantDomain> findByTenantIdAndKindOrderByCreatedAt(Long tenantId, TenantDomain.Kind kind);

    Optional<TenantDomain> findByIdAndTenantId(Long id, Long tenantId);
}
