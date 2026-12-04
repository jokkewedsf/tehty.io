package com.erp.backend.repositories;

import com.erp.backend.entities.Talo80Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface Talo80CategoryRepository extends JpaRepository<Talo80Category, Long> {
    Optional<Talo80Category> findByTenantIdAndCode(Long tenantId, String code);
}
