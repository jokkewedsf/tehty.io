package com.erp.backend.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.erp.backend.boards.BoardCard;
import com.erp.backend.boards.BoardCardRepository;
import com.erp.backend.entities.Project;
import com.erp.backend.repositories.ProjectRepository;

/**
 * What a person's calendar should contain: scheduled visits (the job's times are Finnish local time)
 * and, in the feed, board cards with a due date. Runs in the caller's tenant scope.
 */
@Component
public class CalendarEvents {

    /** Visits this far back and ahead are included. */
    public static final int DAYS_BACK = 30;
    public static final int DAYS_AHEAD = 180;

    private final ProjectRepository projects;
    private final BoardCardRepository cards;
    private final ZoneId zone;
    private final String uidDomain;

    public CalendarEvents(ProjectRepository projects, BoardCardRepository cards,
                          @Value("${app.calendar.zone:Europe/Helsinki}") String zone,
                          @Value("${app.calendar.uid-domain:tehty.io}") String uidDomain) {
        this.projects = projects;
        this.cards = cards;
        this.zone = ZoneId.of(zone);
        this.uidDomain = uidDomain;
    }

    /** Visits of one technician, or of everyone when {@code userId} is null. */
    public List<CalendarEvent> visits(long tenantId, Long userId) {
        LocalDateTime from = LocalDateTime.now(zone).minusDays(DAYS_BACK);
        LocalDateTime to = LocalDateTime.now(zone).plusDays(DAYS_AHEAD);
        List<CalendarEvent> events = new ArrayList<>();
        for (Project project : projects.findByTenantId(tenantId)) {
            if (project.getScheduledStart() == null) continue;
            if (userId != null && !Objects.equals(project.getTechnicianId(), userId)) continue;
            if (project.getScheduledStart().isBefore(from) || project.getScheduledStart().isAfter(to)) continue;
            events.add(visit(project));
        }
        return events;
    }

    public CalendarEvent visit(Project project) {
        LocalDateTime start = project.getScheduledStart();
        LocalDateTime end = project.getScheduledEnd() != null && project.getScheduledEnd().isAfter(start)
            ? project.getScheduledEnd() : start.plusHours(1);
        String title = (project.getCode() == null ? "" : project.getCode() + " ") + project.getName();
        StringBuilder description = new StringBuilder();
        if (project.getClientName() != null) description.append("Asiakas: ").append(project.getClientName()).append('\n');
        if (project.getDescription() != null) description.append(project.getDescription()).append('\n');
        description.append("Kenttä: työ ").append(project.getCode() == null ? project.getId() : project.getCode());
        return new CalendarEvent("visit-" + project.getId() + "@" + uidDomain, project.getId(), title.trim(),
            description.toString().trim(), project.getSiteAddress(), toInstant(start), toInstant(end), null);
    }

    /** Board cards assigned to the user (or all, when null) that have a due date, as all-day events. */
    public List<CalendarEvent> dueCards(long tenantId, Long userId) {
        LocalDate from = LocalDate.now(zone).minusDays(DAYS_BACK);
        LocalDate to = LocalDate.now(zone).plusDays(DAYS_AHEAD);
        List<CalendarEvent> events = new ArrayList<>();
        for (BoardCard card : cards.findDueOf(tenantId)) {
            if (userId != null && (card.getAssignee() == null || !card.getAssignee().getId().equals(userId))) continue;
            if (card.getDueDate().isBefore(from) || card.getDueDate().isAfter(to)) continue;
            String description = card.getDescription() == null ? "Kenttä: taulun kortti" : card.getDescription() + "\nKenttä: taulun kortti";
            events.add(new CalendarEvent("card-" + card.getId() + "@" + uidDomain, null, "Määräpäivä: " + card.getTitle(),
                description, null, null, null, card.getDueDate()));
        }
        return events;
    }

    public Instant toInstant(LocalDateTime local) {
        return local.atZone(zone).toInstant();
    }
}
