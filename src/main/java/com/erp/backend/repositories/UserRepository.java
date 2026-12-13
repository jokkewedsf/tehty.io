package com.erp.backend.repositories;

import com.erp.backend.entities.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    @Query("SELECT u FROM User u JOIN FETCH u.tenant WHERE u.email = :email")
    Optional<User> findWithTenantByEmail(@Param("email") String email);
    @Query("SELECT u FROM User u JOIN FETCH u.tenant WHERE u.id = :id")
    Optional<User> findWithTenantById(@Param("id") Long id);

    boolean existsByEmailIgnoreCase(String email);

    @Query("SELECT u FROM User u WHERE u.tenant.id = :tenantId ORDER BY u.lastName, u.firstName")
    List<User> findByTenant(@Param("tenantId") Long tenantId);

    Optional<User> findByEmailAndTenantId(String email, Long tenantId);

    @Query("SELECT u FROM User u WHERE u.id = :id AND u.tenant.id = :tenantId")
    Optional<User> findByIdAndTenantId(@Param("id") Long id, @Param("tenantId") Long tenantId);


    /** Records a successful login, without loading or saving the whole user. */
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update User u set u.lastLoginAt = :at where u.id = :id")
    int touchLastLogin(@org.springframework.data.repository.query.Param("id") Long id,
                       @org.springframework.data.repository.query.Param("at") java.time.Instant at);
}
