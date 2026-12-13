package com.erp.backend.calendar;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CalendarFeedRepository extends JpaRepository<CalendarRows.Feed, Long> {
    Optional<CalendarRows.Feed> findByUserId(Long userId);

    Optional<CalendarRows.Feed> findByTokenHash(String tokenHash);
}
