package com.erp.backend.calendar;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * One event for a calendar: a scheduled visit (start and end) or a card's due date (all day).
 * {@code projectId} is set for visits; those are the events pushed to connected calendars.
 */
public record CalendarEvent(String uid, Long projectId, String title, String description, String location,
                            Instant start, Instant end, LocalDate allDay) {

    /** Changes when anything the calendar shows changes; unchanged events are not sent again. */
    public String contentHash() {
        String text = String.join("\u0000", title, String.valueOf(description), String.valueOf(location),
            String.valueOf(start), String.valueOf(end), String.valueOf(allDay));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
