package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Task;
import com.erp.backend.services.TaskService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/tasks")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class TaskController {

    private final TaskService taskService;
    private final com.erp.backend.config.CurrentTenant currentTenant;

    public TaskController(TaskService taskService, com.erp.backend.config.CurrentTenant currentTenant) {
        this.taskService = taskService;
        this.currentTenant = currentTenant;
    }

    @GetMapping
    public ResponseEntity<List<TaskSummary>> listTasks(@CompanyId Long tenantId) {
        return ResponseEntity.ok(taskService.findByTenant(tenantId).stream()
            .map(TaskSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/{taskId}")
    public ResponseEntity<TaskSummary> getTask(@CompanyId Long tenantId,
                                      @PathVariable Long taskId) {
        return taskService.findById(tenantId, taskId)
            .map(task -> ResponseEntity.ok(TaskSummary.from(task)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{taskId}")
    public ResponseEntity<TaskSummary> updateTask(@CompanyId Long tenantId,
                                                  @PathVariable Long taskId,
                                                  @RequestBody UpdateTaskRequest request) {
        Task task = taskService.updateTask(tenantId, taskId, request.title(), request.description(),
            request.status(), request.priority(), request.dueDate(), request.assigneeId());
        return ResponseEntity.ok(TaskSummary.from(task));
    }

    @PostMapping
    public ResponseEntity<TaskSummary> createTask(@CompanyId Long tenantId,
                                          @RequestBody CreateTaskRequest request) {
        // Without a chosen person the task goes to whoever creates it.
        Long assignee = request.assigneeId() != null ? request.assigneeId() : currentTenant.requireUser().getId();
        Task task = taskService.createTask(tenantId, request.projectId(), assignee, request.title(), request.description(),
            request.priority(), request.status(), request.dueDate());
        return ResponseEntity.ok(TaskSummary.from(task));
    }

    public record CreateTaskRequest(Long projectId,
                                   Long assigneeId,
                                   String title,
                                   String description,
                                   String priority,
                                   String status,
                                   LocalDate dueDate) {
    }

    public record UpdateTaskRequest(String title, String description, String status, String priority, LocalDate dueDate,
                                    Long assigneeId) {
    }

    public record TaskSummary(Long id, String title, String description, String status, String priority,
                              LocalDate dueDate, BigDecimal estimatedHours, Long projectId, String projectName,
                              Long assigneeId, String assigneeName) {
        static TaskSummary from(Task task) {
            return new TaskSummary(task.getId(), task.getTitle(), task.getDescription(),
                task.getStatus() == null ? null : task.getStatus().name(),
                task.getPriority() == null ? null : task.getPriority().name(),
                task.getDueDate(), task.getEstimatedHours(),
                task.getProject() == null ? null : task.getProject().getId(),
                task.getProject() == null ? null : task.getProject().getName(),
                task.getAssignee() == null ? null : task.getAssignee().getId(),
                task.getAssignee() == null ? null : task.getAssignee().getFirstName() + " " + task.getAssignee().getLastName());
        }
    }
}
