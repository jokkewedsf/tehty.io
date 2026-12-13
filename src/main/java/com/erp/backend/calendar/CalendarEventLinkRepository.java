package com.erp.backend.calendar;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CalendarEventLinkRepository extends JpaRepository<CalendarRows.EventLink, Long> {
    List<CalendarRows.EventLink> findByConnectionId(Long connectionId);

    @Modifying
    @Query("delete from CalendarEventLink l where l.connectionId = :connectionId")
    int deleteByConnection(@Param("connectionId") Long connectionId);
}
