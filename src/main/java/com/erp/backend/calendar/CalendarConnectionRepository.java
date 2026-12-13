package com.erp.backend.calendar;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CalendarConnectionRepository extends JpaRepository<CalendarRows.Connection, Long> {
    List<CalendarRows.Connection> findByUserId(Long userId);

    List<CalendarRows.Connection> findByTenantId(Long tenantId);

    Optional<CalendarRows.Connection> findByUserIdAndProvider(Long userId, CalendarRows.Provider provider);

    List<CalendarRows.Connection> findByStatus(String status);
}
