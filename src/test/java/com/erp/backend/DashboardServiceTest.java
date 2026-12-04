package com.erp.backend;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.enums.TaskPriority;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.DashboardService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class DashboardServiceTest {

    @Autowired
    private DashboardService dashboardService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private QuoteRepository quoteRepository;

    @Test
    void shouldAggregateTenantDashboardMetrics() {
        Tenant tenant = new Tenant();
        tenant.setName("Dashboard Tenant");
        tenant.setSubdomain("dashboard-tenant");
        tenant = tenantRepository.save(tenant);

        Customer customer = new Customer();
        customer.setTenant(tenant);
        customer.setName("Customer One");
        customer.setType(CustomerType.COMPANY);
        customer.setStatus(CustomerStatus.ACTIVE);
        customer = customerRepository.save(customer);

        Project activeProject = new Project();
        activeProject.setTenant(tenant);
        activeProject.setName("Active Project");
        activeProject.setClientName("Customer One");
        activeProject.setStatus(ProjectStatus.ACTIVE);
        activeProject.setStartDate(LocalDate.now());
        activeProject.setEndDate(LocalDate.now().plusDays(30));
        activeProject.setBudget(new BigDecimal("10000.00"));
        activeProject.setRealizedCost(new BigDecimal("6500.00"));
        projectRepository.save(activeProject);

        Project completedProject = new Project();
        completedProject.setTenant(tenant);
        completedProject.setName("Completed Project");
        completedProject.setClientName("Customer One");
        completedProject.setStatus(ProjectStatus.COMPLETED);
        completedProject.setStartDate(LocalDate.now().minusDays(40));
        completedProject.setEndDate(LocalDate.now().minusDays(5));
        completedProject.setBudget(new BigDecimal("12000.00"));
        completedProject.setRealizedCost(new BigDecimal("11500.00"));
        projectRepository.save(completedProject);

        Task task = new Task();
        task.setTenant(tenant);
        task.setTitle("Install cladding");
        task.setDescription("Proceed with second batch");
        task.setStatus(TaskStatus.IN_PROGRESS);
        task.setPriority(TaskPriority.HIGH);
        task.setDueDate(LocalDate.now().plusDays(2));
        task.setEstimatedHours(new BigDecimal("8.00"));
        task.setActualHours(BigDecimal.ZERO);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskRepository.save(task);

        Quote quote = new Quote();
        quote.setTenant(tenant);
        quote.setCustomer(customer);
        quote.setQuoteNumber("Q-1001");
        quote.setTitle("Kitchen remodel");
        quote.setSubtotal(new BigDecimal("2000.00"));
        quote.setVat(new BigDecimal("500.00"));
        quote.setTotalAmount(new BigDecimal("2500.00"));
        quote.setTargetMargin(new BigDecimal("200.00"));
        quote.setStatus(QuoteStatus.DRAFT);
        quote.setValidityDate(LocalDate.now().plusDays(30));
        quote.setCreatedAt(LocalDateTime.now());
        quote.setUpdatedAt(LocalDateTime.now());
        quoteRepository.save(quote);

        var summary = dashboardService.getSummary(tenant.getId());

        assertThat(summary.customerCount()).isEqualTo(1);
        assertThat(summary.projectCount()).isEqualTo(2);
        assertThat(summary.openProjectCount()).isEqualTo(1);
        assertThat(summary.taskCount()).isEqualTo(1);
        assertThat(summary.quoteCount()).isEqualTo(1);
    }
}
