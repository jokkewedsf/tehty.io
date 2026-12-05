package com.erp.backend.controllers;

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

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    public ResponseEntity<List<TaskSummary>> listTasks(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(taskService.findByTenant(tenantId).stream()
            .map(TaskSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/{taskId}")
    public ResponseEntity<TaskSummary> getTask(@RequestHeader("X-Tenant-Id") Long tenantId,
                                      @PathVariable Long taskId) {
        return taskService.findById(tenantId, taskId)
            .map(task -> ResponseEntity.ok(TaskSummary.from(task)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{taskId}")
    public ResponseEntity<TaskSummary> updateTask(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                  @PathVariable Long taskId,
                                                  @RequestBody UpdateTaskRequest request) {
        Task task = taskService.updateTask(tenantId, taskId, request.title(), request.description(),
            request.status(), request.priority(), request.dueDate());
        return ResponseEntity.ok(TaskSummary.from(task));
    }

    @PostMapping
    public ResponseEntity<TaskSummary> createTask(@RequestHeader("X-Tenant-Id") Long tenantId,
                                          @RequestBody CreateTaskRequest request) {
        Task task = taskService.createTask(
            tenantId,
            request.projectId(),
            request.assigneeId(),
            request.title(),
            request.description(),
            request.priority(),
            request.dueDate()
        );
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

    public record UpdateTaskRequest(String title, String description, String status, String priority, LocalDate dueDate) {
    }

    public record TaskSummary(Long id, String title, String description, String status, String priority,
                              LocalDate dueDate, BigDecimal estimatedHours, Long projectId, String projectName) {
        static TaskSummary from(Task task) {
            return new TaskSummary(task.getId(), task.getTitle(), task.getDescription(),
                task.getStatus() == null ? null : task.getStatus().name(),
                task.getPriority() == null ? null : task.getPriority().name(),
                task.getDueDate(), task.getEstimatedHours(),
                task.getProject() == null ? null : task.getProject().getId(),
                task.getProject() == null ? null : task.getProject().getName());
        }
    }
}
