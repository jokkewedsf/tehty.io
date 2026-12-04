package com.erp.backend;

import com.erp.backend.entities.Project;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.enums.TaskPriority;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class TaskServiceTest {

    @Autowired
    private TaskService taskService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Test
    void shouldCreateTaskForProjectAndAssignee() {
        Tenant tenant = new Tenant();
        tenant.setName("Task Tenant");
        tenant.setSubdomain("task-tenant");
        tenant = tenantRepository.save(tenant);

        User user = new User();
        user.setTenant(tenant);
        user.setFirstName("Emma");
        user.setLastName("Worker");
        user.setEmail("emma@tasktenant.fi");
        user.setPassword("secret");
        user.setRole(Role.FIELD_WORKER);
        user = userRepository.save(user);

        Project project = new Project();
        project.setTenant(tenant);
        project.setName("Kitchen Remodel");
        project.setClientName("Northline Homes");
        project.setStatus(ProjectStatus.PLANNING);
        project.setStartDate(LocalDate.now());
        project.setEndDate(LocalDate.now().plusDays(30));
        project.setBudget(new BigDecimal("22000.00"));
        project.setRealizedCost(new BigDecimal("15000.00"));
        project = projectRepository.save(project);

        Task task = taskService.createTask(
            tenant.getId(),
            project.getId(),
            user.getId(),
            "Install windows",
            "Fit and seal all kitchen windows before inspection.",
            "HIGH",
            LocalDate.now().plusDays(3)
        );

        assertThat(task.getId()).isNotNull();
        assertThat(task.getStatus()).isEqualTo(TaskStatus.NOT_STARTED);
        assertThat(task.getPriority()).isEqualTo(TaskPriority.HIGH);
        assertThat(taskRepository.findByTenantId(tenant.getId())).hasSize(1);
    }
}
