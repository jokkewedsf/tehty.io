package com.erp.backend.boards;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Work boards. Everyone except read-only users can add, edit and move cards; creating, renaming and
 * deleting boards and columns, and deleting other people's cards, is for owners and office.
 * Positions are 0..n-1 within a board or column and renumbered on every move, which keeps them simple.
 */
@Service
public class BoardService {

    public static final int MAX_CHECKLIST_ITEMS = 50;
    public static final int MAX_LABELS = 10;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Ready-made boards: name and columns. */
    public enum Template {
        TYOT("Työt", "Uudet pyynnöt", "Tarjottu", "Sovittu", "Työn alla", "Valmis", "Laskutettu"),
        HUOLTO("Huolto", "Tulossa", "Tällä viikolla", "Työn alla", "Tehty"),
        MYYNTI("Myynti", "Liidit", "Yhteydenotto", "Tarjous lähetetty", "Voitettu", "Hävitty"),
        TYHJA("Uusi taulu", "Tehtävät", "Työn alla", "Valmis");

        final String name;
        final List<String> columns;

        Template(String name, String... columns) {
            this.name = name;
            this.columns = Arrays.asList(columns);
        }
    }

    public record ChecklistItem(String text, boolean done) {
    }

    public record BoardSummary(Long id, String name, long cards) {
    }

    public record CardView(Long id, Long columnId, int position, String title, String description, List<String> labels,
                           LocalDate dueDate, Long assigneeId, String assigneeName, Long projectId, String projectName,
                           String projectCode, Long customerId, String customerName, List<ChecklistItem> checklist,
                           Long createdById) {
    }

    public record ColumnView(Long id, String name, int position, List<CardView> cards) {
    }

    public record BoardView(Long id, String name, List<ColumnView> columns) {
    }

    /** A card's editable fields. On update, every field is replaced (null clears it). */
    public record CardInput(String title, String description, List<String> labels, LocalDate dueDate, Long assigneeId,
                            Long projectId, Long customerId, List<ChecklistItem> checklist) {
    }

    private final BoardRepository boards;
    private final BoardColumnRepository columns;
    private final BoardCardRepository cards;
    private final UserRepository users;
    private final ProjectRepository projects;
    private final CustomerRepository customers;

    public BoardService(BoardRepository boards, BoardColumnRepository columns, BoardCardRepository cards,
                        UserRepository users, ProjectRepository projects, CustomerRepository customers) {
        this.boards = boards;
        this.columns = columns;
        this.cards = cards;
        this.users = users;
        this.projects = projects;
        this.customers = customers;
    }

    @Transactional(readOnly = true)
    public List<BoardSummary> list(User user) {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : cards.countPerBoard(tenantId(user))) counts.put((Long) row[0], (Long) row[1]);
        return boards.findAllOf(tenantId(user)).stream()
            .map((board) -> new BoardSummary(board.getId(), board.getName(), counts.getOrDefault(board.getId(), 0L)))
            .toList();
    }

    @Transactional
    public BoardView create(User user, String name, String template) {
        requireOffice(user);
        Template chosen = parseTemplate(template);
        Board board = new Board();
        board.setTenant(user.getTenant());
        board.setName(name == null || name.isBlank() ? chosen.name : clean(name, 120, "Taulun nimi"));
        board.setPosition(boards.findAllOf(tenantId(user)).size());
        boards.save(board);
        for (int i = 0; i < chosen.columns.size(); i++) {
            BoardColumn column = new BoardColumn();
            column.setTenant(user.getTenant());
            column.setBoard(board);
            column.setName(chosen.columns.get(i));
            column.setPosition(i);
            columns.save(column);
        }
        return view(user, board.getId());
    }

    @Transactional(readOnly = true)
    public BoardView view(User user, Long boardId) {
        Board board = board(user, boardId);
        Map<Long, List<CardView>> byColumn = new HashMap<>();
        for (BoardCard card : cards.findOnBoard(board.getId())) {
            byColumn.computeIfAbsent(card.getColumn().getId(), (id) -> new ArrayList<>()).add(toView(card));
        }
        List<ColumnView> columnViews = columns.findOnBoard(board.getId()).stream()
            .map((column) -> new ColumnView(column.getId(), column.getName(), column.getPosition(),
                byColumn.getOrDefault(column.getId(), List.of())))
            .toList();
        return new BoardView(board.getId(), board.getName(), columnViews);
    }

    @Transactional
    public BoardView rename(User user, Long boardId, String name) {
        requireOffice(user);
        board(user, boardId).setName(clean(name, 120, "Taulun nimi"));
        return view(user, boardId);
    }

    @Transactional
    public void delete(User user, Long boardId) {
        requireOffice(user);
        Board board = board(user, boardId);
        cards.deleteOnBoard(board.getId());
        columns.deleteOnBoard(board.getId());
        boards.delete(board);
    }

    @Transactional
    public BoardView addColumn(User user, Long boardId, String name) {
        requireOffice(user);
        Board board = board(user, boardId);
        BoardColumn column = new BoardColumn();
        column.setTenant(user.getTenant());
        column.setBoard(board);
        column.setName(clean(name, 120, "Sarakkeen nimi"));
        column.setPosition(columns.findOnBoard(boardId).size());
        columns.save(column);
        return view(user, boardId);
    }

    /** Renames a column and, when {@code position} is given, moves it there. */
    @Transactional
    public BoardView updateColumn(User user, Long columnId, String name, Integer position) {
        requireOffice(user);
        BoardColumn column = column(user, columnId);
        if (name != null) column.setName(clean(name, 120, "Sarakkeen nimi"));
        if (position != null) {
            List<BoardColumn> ordered = new ArrayList<>(columns.findOnBoard(column.getBoard().getId()));
            ordered.removeIf((other) -> other.getId().equals(columnId));
            ordered.add(Math.max(0, Math.min(position, ordered.size())), column);
            for (int i = 0; i < ordered.size(); i++) ordered.get(i).setPosition(i);
        }
        return view(user, column.getBoard().getId());
    }

    /** Deletes an empty column. A column with cards is refused, so no card disappears by accident. */
    @Transactional
    public BoardView deleteColumn(User user, Long columnId) {
        requireOffice(user);
        BoardColumn column = column(user, columnId);
        if (cards.countInColumn(columnId) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Siirrä kortit ensin pois sarakkeesta.");
        }
        Long boardId = column.getBoard().getId();
        columns.delete(column);
        columns.flush();
        List<BoardColumn> rest = columns.findOnBoard(boardId);
        for (int i = 0; i < rest.size(); i++) rest.get(i).setPosition(i);
        return view(user, boardId);
    }

    /** Adds a card to the end of a column. */
    @Transactional
    public CardView addCard(User user, Long columnId, CardInput input) {
        requireWriter(user);
        BoardColumn column = column(user, columnId);
        BoardCard card = new BoardCard();
        card.setTenant(user.getTenant());
        card.setBoard(column.getBoard());
        card.setColumn(column);
        card.setPosition((int) cards.countInColumn(columnId));
        card.setCreatedBy(user);
        apply(user, card, input);
        cards.save(card);
        return toView(card);
    }

    @Transactional
    public CardView updateCard(User user, Long cardId, CardInput input) {
        requireWriter(user);
        BoardCard card = card(user, cardId);
        apply(user, card, input);
        return toView(card);
    }

    /** Moves a card to {@code index} in a column, on the same board or another of the company's boards. */
    @Transactional
    public CardView move(User user, Long cardId, Long columnId, int index) {
        requireWriter(user);
        BoardCard card = card(user, cardId);
        BoardColumn target = column(user, columnId);
        BoardColumn source = card.getColumn();
        if (!source.getId().equals(target.getId())) {
            List<BoardCard> left = new ArrayList<>(cards.findInColumn(source.getId()));
            left.removeIf((other) -> other.getId().equals(cardId));
            for (int i = 0; i < left.size(); i++) left.get(i).setPosition(i);
        }
        List<BoardCard> ordered = new ArrayList<>(cards.findInColumn(target.getId()));
        ordered.removeIf((other) -> other.getId().equals(cardId));
        ordered.add(Math.max(0, Math.min(index, ordered.size())), card);
        card.setColumn(target);
        card.setBoard(target.getBoard());
        for (int i = 0; i < ordered.size(); i++) ordered.get(i).setPosition(i);
        return toView(card);
    }

    @Transactional
    public void deleteCard(User user, Long cardId) {
        requireWriter(user);
        BoardCard card = card(user, cardId);
        boolean own = card.getCreatedBy() != null && card.getCreatedBy().getId().equals(user.getId());
        if (!own && !user.getRole().actsForOthers()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vain toimisto voi poistaa toisen tekemän kortin.");
        }
        Long columnId = card.getColumn().getId();
        cards.delete(card);
        cards.flush();
        List<BoardCard> rest = cards.findInColumn(columnId);
        for (int i = 0; i < rest.size(); i++) rest.get(i).setPosition(i);
    }

    private void apply(User user, BoardCard card, CardInput input) {
        if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Kortin tiedot puuttuvat.");
        card.setTitle(clean(input.title(), 200, "Otsikko"));
        card.setDescription(optional(input.description(), 4000, "Kuvaus"));
        card.setLabels(labels(input.labels()));
        card.setDueDate(input.dueDate());
        Long tenantId = tenantId(user);
        card.setAssignee(input.assigneeId() == null ? null : users.findByIdAndTenantId(input.assigneeId(), tenantId)
            .orElseThrow(() -> bad("Tekijää ei löydy.")));
        card.setProject(input.projectId() == null ? null : projects.findByIdAndTenantId(input.projectId(), tenantId)
            .orElseThrow(() -> bad("Työtä ei löydy.")));
        card.setCustomer(input.customerId() == null ? null : customers.findByIdAndTenantId(input.customerId(), tenantId)
            .orElseThrow(() -> bad("Asiakasta ei löydy.")));
        card.setChecklist(checklist(input.checklist()));
    }

    private CardView toView(BoardCard card) {
        User assignee = card.getAssignee();
        return new CardView(card.getId(), card.getColumn().getId(), card.getPosition(), card.getTitle(), card.getDescription(),
            card.getLabels() == null || card.getLabels().isEmpty() ? List.of() : List.of(card.getLabels().split("\n")),
            card.getDueDate(),
            assignee == null ? null : assignee.getId(),
            assignee == null ? null : (assignee.getFirstName() + " " + assignee.getLastName()).trim(),
            card.getProject() == null ? null : card.getProject().getId(),
            card.getProject() == null ? null : card.getProject().getName(),
            card.getProject() == null ? null : card.getProject().getCode(),
            card.getCustomer() == null ? null : card.getCustomer().getId(),
            card.getCustomer() == null ? null : card.getCustomer().getName(),
            readChecklist(card.getChecklist()),
            card.getCreatedBy() == null ? null : card.getCreatedBy().getId());
    }

    private static String labels(List<String> labels) {
        if (labels == null || labels.isEmpty()) return null;
        List<String> cleaned = labels.stream().map((label) -> label == null ? "" : label.replace("\n", " ").trim())
            .filter((label) -> !label.isEmpty()).map((label) -> label.length() > 40 ? label.substring(0, 40) : label)
            .distinct().toList();
        if (cleaned.size() > MAX_LABELS) throw bad("Kortilla voi olla enintään " + MAX_LABELS + " tunnistetta.");
        return cleaned.isEmpty() ? null : String.join("\n", cleaned);
    }

    /** The stored form of a checklist (null when empty). */
    static String checklistJson(List<ChecklistItem> items) {
        return checklist(items);
    }

    private static String checklist(List<ChecklistItem> items) {
        if (items == null || items.isEmpty()) return null;
        if (items.size() > MAX_CHECKLIST_ITEMS) throw bad("Tarkistuslistalla voi olla enintään " + MAX_CHECKLIST_ITEMS + " kohtaa.");
        List<ChecklistItem> cleaned = items.stream()
            .filter((item) -> item != null && item.text() != null && !item.text().isBlank())
            .map((item) -> new ChecklistItem(item.text().trim().length() > 200 ? item.text().trim().substring(0, 200) : item.text().trim(), item.done()))
            .toList();
        try {
            return cleaned.isEmpty() ? null : JSON.writeValueAsString(cleaned);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<ChecklistItem> readChecklist(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return JSON.readValue(json, new TypeReference<List<ChecklistItem>>() { });
        } catch (Exception e) {
            return List.of();
        }
    }

    private Board board(User user, Long id) {
        return boards.find(id, tenantId(user)).orElseThrow(() -> notFound("Taulua ei löydy."));
    }

    private BoardColumn column(User user, Long id) {
        return columns.find(id, tenantId(user)).orElseThrow(() -> notFound("Saraketta ei löydy."));
    }

    private BoardCard card(User user, Long id) {
        return cards.find(id, tenantId(user)).orElseThrow(() -> notFound("Korttia ei löydy."));
    }

    private static Template parseTemplate(String template) {
        if (template == null || template.isBlank()) return Template.TYHJA;
        try {
            return Template.valueOf(template);
        } catch (IllegalArgumentException e) {
            throw bad("Tuntematon taulupohja.");
        }
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vain omistaja ja toimisto voivat muokata tauluja ja sarakkeita.");
        }
    }

    private static void requireWriter(User user) {
        if (user.getRole() == com.erp.backend.enums.Role.READ_ONLY) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sinulla on lukuoikeus, joten et voi muuttaa tietoja.");
        }
    }

    private static Long tenantId(User user) {
        return user.getTenant().getId();
    }

    private static String clean(String value, int max, String field) {
        if (value == null || value.isBlank()) throw bad(field + " puuttuu.");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw bad(field + " on liian pitkä (enintään " + max + " merkkiä).");
        return trimmed;
    }

    private static String optional(String value, int max, String field) {
        return value == null || value.isBlank() ? null : clean(value, max, field);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
