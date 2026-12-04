package com.erp.backend.controllers;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.WorkPhase;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.WorkPhaseRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/field")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class FieldController {

    private final ProjectRepository projectRepository;
    private final WorkPhaseRepository workPhaseRepository;
    private final QuoteRepository quoteRepository;

    public FieldController(ProjectRepository projectRepository,
                          WorkPhaseRepository workPhaseRepository,
                          QuoteRepository quoteRepository) {
        this.projectRepository = projectRepository;
        this.workPhaseRepository = workPhaseRepository;
        this.quoteRepository = quoteRepository;
    }

    @GetMapping("/projects")
    public ResponseEntity<List<Project>> getProjects() {
        return ResponseEntity.ok(projectRepository.findAll());
    }

    @GetMapping("/quotes/drafts")
    public ResponseEntity<List<Quote>> getDraftQuotes() {
        return ResponseEntity.ok(quoteRepository.findAll());
    }

    @PostMapping("/work-phases")
    public ResponseEntity<WorkPhase> createWorkPhase(@RequestBody WorkPhase workPhase) {
        return ResponseEntity.ok(workPhaseRepository.save(workPhase));
    }
}
