package com.erp.backend.repositories;

import com.erp.backend.entities.PriceList;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PriceListRepository extends JpaRepository<PriceList, Long> {
    @Query("SELECT pl FROM PriceList pl WHERE pl.id = :id AND pl.tenant.id = :tenantId")
    Optional<PriceList> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT pl FROM PriceList pl WHERE pl.tenant.id = :tenantId")
    List<PriceList> findByTenantId(@Param("tenantId") Long tenantId);
}
