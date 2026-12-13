package com.erp.backend.boards;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;

/**
 * Fills a demo company's "Työt" board: its jobs placed by status, plus a few new requests with
 * labels and checklists, so a prospect sees a working board. Runs inside the demo's import.
 */
@Component
public class DemoBoards {

    private static final Map<ProjectStatus, Integer> COLUMN_BY_STATUS = Map.of(
        ProjectStatus.LEAD, 0, ProjectStatus.PLANNING, 2, ProjectStatus.ON_HOLD, 2,
        ProjectStatus.ACTIVE, 3, ProjectStatus.COMPLETED, 4, ProjectStatus.CANCELLED, 4);

    private final TenantRepository tenants;
    private final ProjectRepository projects;
    private final UserRepository users;
    private final BoardRepository boards;
    private final BoardColumnRepository columns;
    private final BoardCardRepository cards;

    public DemoBoards(TenantRepository tenants, ProjectRepository projects, UserRepository users, BoardRepository boards,
                      BoardColumnRepository columns, BoardCardRepository cards) {
        this.tenants = tenants;
        this.projects = projects;
        this.users = users;
        this.boards = boards;
        this.columns = columns;
        this.cards = cards;
    }

    public void fill(long tenantId) {
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        Board board = new Board();
        board.setTenant(tenant);
        board.setName(BoardService.Template.TYOT.name);
        board.setPosition(0);
        boards.save(board);
        List<BoardColumn> made = new ArrayList<>();
        for (int i = 0; i < BoardService.Template.TYOT.columns.size(); i++) {
            BoardColumn column = new BoardColumn();
            column.setTenant(tenant);
            column.setBoard(board);
            column.setName(BoardService.Template.TYOT.columns.get(i));
            column.setPosition(i);
            made.add(columns.save(column));
        }
        List<User> technicians = users.findByTenant(tenantId).stream().filter((user) -> user.getRole() == Role.TECHNICIAN).toList();
        int[] counts = new int[made.size()];
        LocalDate today = LocalDate.now();

        add(tenant, board, made.get(0), counts, "Vuotava hana, Kauppakatu 3", "Asiakas soitti, toivoo käyntiä tällä viikolla.",
            List.of("Kiireellinen"), today.plusDays(2), null, null, List.of());
        add(tenant, board, made.get(0), counts, "Tarjouspyyntö: kylpyhuoneen remontti", "Pyyntö verkkosivuilta. Kuvat sähköpostissa.",
            List.of("Tarjous"), today.plusDays(5), null, null,
            List.of(new BoardService.ChecklistItem("Sovi katselmus", false), new BoardService.ChecklistItem("Mittaa ja kuvaa", false),
                new BoardService.ChecklistItem("Lähetä tarjous", false)));
        add(tenant, board, made.get(1), counts, "Huoltosopimus: As Oy Rantapuisto", "Vuosihuolto 24 asuntoa, tarjous lähetetty.",
            List.of("Sopimus"), today.plusDays(10), null, null, List.of());

        int index = 0;
        for (Project project : projects.findByTenantId(tenantId)) {
            int column = COLUMN_BY_STATUS.getOrDefault(project.getStatus(), 2);
            User assignee = technicians.isEmpty() ? null : technicians.get(index++ % technicians.size());
            add(tenant, board, made.get(column), counts, project.getName(), project.getDescription(), List.of(),
                project.getEndDate(), assignee, project,
                column == 3 ? List.of(new BoardService.ChecklistItem("Materiaalit tilattu", true),
                    new BoardService.ChecklistItem("Asennus", false), new BoardService.ChecklistItem("Asiakkaan kuittaus", false))
                    : List.of());
        }
    }

    private void add(Tenant tenant, Board board, BoardColumn column, int[] counts, String title, String description,
                     List<String> labels, LocalDate due, User assignee, Project project, List<BoardService.ChecklistItem> checklist) {
        BoardCard card = new BoardCard();
        card.setTenant(tenant);
        card.setBoard(board);
        card.setColumn(column);
        card.setPosition(counts[column.getPosition()]++);
        card.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        card.setDescription(description == null || description.length() <= 4000 ? description : description.substring(0, 4000));
        card.setLabels(labels.isEmpty() ? null : String.join("\n", labels));
        card.setDueDate(due);
        card.setAssignee(assignee);
        card.setProject(project);
        if (project != null && project.getCustomer() != null) card.setCustomer(project.getCustomer());
        card.setChecklist(BoardService.checklistJson(checklist));
        cards.save(card);
    }
}
