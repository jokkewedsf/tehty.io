package com.erp.backend.repositories;

import com.erp.backend.entities.UserInvite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserInviteRepository extends JpaRepository<UserInvite, Long> {

    @Query("SELECT i FROM UserInvite i JOIN FETCH i.tenant WHERE i.tokenHash = :tokenHash")
    Optional<UserInvite> findByTokenHash(@Param("tokenHash") String tokenHash);

    @Query("SELECT i FROM UserInvite i WHERE i.tenant.id = :tenantId AND i.acceptedAt IS NULL AND i.revokedAt IS NULL ORDER BY i.createdAt DESC")
    List<UserInvite> findOpenByTenant(@Param("tenantId") Long tenantId);

    @Query("SELECT i FROM UserInvite i WHERE i.id = :id AND i.tenant.id = :tenantId")
    Optional<UserInvite> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);
}
