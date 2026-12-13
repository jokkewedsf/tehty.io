package com.erp.backend.repositories;

import com.erp.backend.entities.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TenantRepository extends JpaRepository<Tenant, Long> {
    Optional<Tenant> findBySubdomain(String subdomain);
    Optional<Tenant> findByName(String name);
    boolean existsBySubdomain(String subdomain);
    boolean existsByNameIgnoreCase(String name);

    java.util.Optional<Tenant> findByDemoShareTokenHash(String demoShareTokenHash);
}
