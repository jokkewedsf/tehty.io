package com.erp.backend.calendar;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CalendarOAuthStateRepository extends JpaRepository<CalendarRows.OAuthState, Long> {
    Optional<CalendarRows.OAuthState> findByStateHash(String stateHash);

    @Modifying
    @Query("delete from CalendarOAuthState s where s.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
