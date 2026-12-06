package com.erp.backend.repositories;

import com.erp.backend.entities.Quote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface QuoteRepository extends JpaRepository<Quote, Long> {
    @Query("SELECT q FROM Quote q WHERE q.id = :id AND q.tenant.id = :tenantId")
    Optional<Quote> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);

    @Query("SELECT q FROM Quote q WHERE q.tenant.id = :tenantId ORDER BY q.createdAt DESC")
    List<Quote> findByTenantId(@Param("tenantId") Long tenantId);

    @Query("SELECT q FROM Quote q WHERE q.shareToken = :token")
    Optional<Quote> findByShareToken(@Param("token") String token);
}
