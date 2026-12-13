package com.erp.backend.calendar;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Writes an iCalendar (RFC 5545) file: CRLF line ends, text escaped, lines folded at 75 bytes,
 * times in UTC. Google Calendar, Outlook and Apple Calendar all subscribe to this.
 */
public final class IcsWriter {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private IcsWriter() {
    }

    public static String write(String calendarName, List<CalendarEvent> events) {
        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//Kentta//Kentta//FI");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "METHOD:PUBLISH");
        line(out, "X-WR-CALNAME:" + escape(calendarName));
        line(out, "X-PUBLISHED-TTL:PT30M");
        line(out, "REFRESH-INTERVAL;VALUE=DURATION:PT30M");
        String stamp = UTC.format(Instant.now());
        for (CalendarEvent event : events) {
            line(out, "BEGIN:VEVENT");
            line(out, "UID:" + escape(event.uid()));
            line(out, "DTSTAMP:" + stamp);
            if (event.allDay() != null) {
                line(out, "DTSTART;VALUE=DATE:" + DATE.format(event.allDay()));
                line(out, "DTEND;VALUE=DATE:" + DATE.format(event.allDay().plusDays(1)));
                line(out, "TRANSP:TRANSPARENT");
            } else {
                line(out, "DTSTART:" + UTC.format(event.start()));
                line(out, "DTEND:" + UTC.format(event.end()));
            }
            line(out, "SUMMARY:" + escape(event.title()));
            if (event.description() != null) line(out, "DESCRIPTION:" + escape(event.description()));
            if (event.location() != null) line(out, "LOCATION:" + escape(event.location()));
            line(out, "END:VEVENT");
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    static String escape(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "");
    }

    /** Folds a content line so no physical line is over 75 bytes, never splitting a UTF-8 character. */
    private static void line(StringBuilder out, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= 75) {
            out.append(content).append("\r\n");
            return;
        }
        int limit = 75;
        int used = 0;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < content.length(); ) {
            int codePoint = content.codePointAt(i);
            String character = new String(Character.toChars(codePoint));
            int size = character.getBytes(StandardCharsets.UTF_8).length;
            if (used + size > limit) {
                out.append(current).append("\r\n ");
                current.setLength(0);
                used = 0;
                limit = 74; // continuation lines start with a space
            }
            current.append(character);
            used += size;
            i += Character.charCount(codePoint);
        }
        out.append(current).append("\r\n");
    }
}
