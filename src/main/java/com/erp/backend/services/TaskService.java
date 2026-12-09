package com.erp.backend.services;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.TaskPriority;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class TaskService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;

    public TaskService(TaskRepository taskRepository,
                       ProjectRepository projectRepository,
                       TenantRepository tenantRepository,
                       UserRepository userRepository) {
        this.taskRepository = taskRepository;
        this.projectRepository = projectRepository;
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<Task> findByTenant(Long tenantId) {
        return taskRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<Task> findById(Long tenantId, Long taskId) {
        return taskRepository.findByIdAndTenantId(taskId, tenantId);
    }

    @Transactional(readOnly = true)
    public List<Task> findByAssignee(Long tenantId, Long userId) {
        return taskRepository.findByAssigneeAndTenant(userId, tenantId);
    }

    @Transactional
    public Task createTask(Long tenantId,
                          Long projectId,
                          Long assigneeId,
                          String title,
                          String description,
                          String priority,
                          LocalDate dueDate) {
        return createTask(tenantId, projectId, assigneeId, title, description, priority, null, dueDate);
    }

    @Transactional
    public Task createTask(Long tenantId, Long projectId, Long assigneeId, String title, String description,
                           String priority, String status, LocalDate dueDate) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        if (projectId == null) throw new IllegalArgumentException("Valitse työ");
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        User assignee = assignee(tenantId, assigneeId);

        Task task = new Task();
        task.setTenant(tenant);
        task.setProject(project);
        task.setAssignee(assignee);
        task.setTitle(title == null || title.isBlank() ? "Nimeämätön tehtävä" : title.trim());
        task.setDescription(description);
        task.setStatus(status == null || status.isBlank() ? TaskStatus.NOT_STARTED : TaskStatus.valueOf(status.trim().toUpperCase()));
        task.setPriority(TaskPriority.valueOf(priority == null ? "NORMAL" : priority.trim().toUpperCase()));
        task.setDueDate(dueDate == null ? LocalDate.now().plusDays(7) : dueDate);
        task.setEstimatedHours(BigDecimal.ZERO);
        task.setActualHours(BigDecimal.ZERO);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());

        return taskRepository.save(task);
    }

    @Transactional
    public Task updateTask(Long tenantId, Long taskId, String title, String description, String status, String priority, LocalDate dueDate) {
        return updateTask(tenantId, taskId, title, description, status, priority, dueDate, null);
    }

    @Transactional
    public Task updateTask(Long tenantId, Long taskId, String title, String description, String status, String priority,
                           LocalDate dueDate, Long assigneeId) {
        Task task = findById(tenantId, taskId)
            .orElseThrow(() -> new IllegalArgumentException("Tehtävää ei löydy"));
        if (assigneeId != null) task.setAssignee(assignee(tenantId, assigneeId));
        if (title != null && !title.isBlank()) task.setTitle(title.trim());
        if (description != null) task.setDescription(description);
        if (status != null && !status.isBlank()) task.setStatus(TaskStatus.valueOf(status.trim().toUpperCase()));
        if (priority != null && !priority.isBlank()) task.setPriority(TaskPriority.valueOf(priority.trim().toUpperCase()));
        if (dueDate != null) task.setDueDate(dueDate);
        task.setUpdatedAt(LocalDateTime.now());
        return taskRepository.save(task);
    }

    private User assignee(Long tenantId, Long assigneeId) {
        if (assigneeId == null) throw new IllegalArgumentException("Valitse vastuuhenkilö");
        return userRepository.findByIdAndTenantId(assigneeId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Vastuuhenkilöä ei löydy"));
    }
}
