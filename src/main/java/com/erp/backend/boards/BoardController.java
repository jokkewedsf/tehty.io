package com.erp.backend.boards;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;

/** Work boards, their columns and cards. Rules are in BoardService. */
@RestController
public class BoardController {

    private final BoardService service;
    private final CurrentTenant currentTenant;

    public BoardController(BoardService service, CurrentTenant currentTenant) {
        this.service = service;
        this.currentTenant = currentTenant;
    }

    public record NewBoard(String name, String template) {
    }

    public record Rename(String name) {
    }

    public record ColumnChange(String name, Integer position) {
    }

    public record Move(Long columnId, Integer index) {
    }

    @GetMapping("/api/boards")
    public List<BoardService.BoardSummary> boards() {
        return service.list(user());
    }

    @PostMapping("/api/boards")
    @ResponseStatus(HttpStatus.CREATED)
    public BoardService.BoardView create(@RequestBody NewBoard request) {
        return service.create(user(), request.name(), request.template());
    }

    @GetMapping("/api/boards/{id}")
    public BoardService.BoardView board(@PathVariable Long id) {
        return service.view(user(), id);
    }

    @PutMapping("/api/boards/{id}")
    public BoardService.BoardView rename(@PathVariable Long id, @RequestBody Rename request) {
        return service.rename(user(), id, request.name());
    }

    @DeleteMapping("/api/boards/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(user(), id);
    }

    @PostMapping("/api/boards/{id}/columns")
    @ResponseStatus(HttpStatus.CREATED)
    public BoardService.BoardView addColumn(@PathVariable Long id, @RequestBody Rename request) {
        return service.addColumn(user(), id, request.name());
    }

    @PutMapping("/api/board-columns/{id}")
    public BoardService.BoardView updateColumn(@PathVariable Long id, @RequestBody ColumnChange request) {
        return service.updateColumn(user(), id, request.name(), request.position());
    }

    @DeleteMapping("/api/board-columns/{id}")
    public BoardService.BoardView deleteColumn(@PathVariable Long id) {
        return service.deleteColumn(user(), id);
    }

    @PostMapping("/api/board-columns/{id}/cards")
    @ResponseStatus(HttpStatus.CREATED)
    public BoardService.CardView addCard(@PathVariable Long id, @RequestBody BoardService.CardInput request) {
        return service.addCard(user(), id, request);
    }

    @PutMapping("/api/board-cards/{id}")
    public BoardService.CardView updateCard(@PathVariable Long id, @RequestBody BoardService.CardInput request) {
        return service.updateCard(user(), id, request);
    }

    @PostMapping("/api/board-cards/{id}/move")
    public BoardService.CardView move(@PathVariable Long id, @RequestBody Move request) {
        if (request.columnId() == null) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Kohdesarake puuttuu.");
        }
        return service.move(user(), id, request.columnId(), request.index() == null ? Integer.MAX_VALUE : request.index());
    }

    @DeleteMapping("/api/board-cards/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCard(@PathVariable Long id) {
        service.deleteCard(user(), id);
    }

    private User user() {
        return currentTenant.requireUser();
    }
}
