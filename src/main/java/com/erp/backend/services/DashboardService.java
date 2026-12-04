package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Task;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DashboardService {

    private final CustomerRepository customerRepository;
    private final ProjectRepository projectRepository;
    private final TaskRepository taskRepository;
    private final QuoteRepository quoteRepository;

    public DashboardService(CustomerRepository customerRepository,
                           ProjectRepository projectRepository,
                           TaskRepository taskRepository,
                           QuoteRepository quoteRepository) {
        this.customerRepository = customerRepository;
        this.projectRepository = projectRepository;
        this.taskRepository = taskRepository;
        this.quoteRepository = quoteRepository;
    }

    @Transactional(readOnly = true)
    public DashboardSummary getSummary(Long tenantId) {
        List<Customer> customers = customerRepository.findByTenantId(tenantId);
        List<Project> projects = projectRepository.findByTenantId(tenantId);
        List<Task> tasks = taskRepository.findByTenantId(tenantId);
        List<Quote> quotes = quoteRepository.findByTenantId(tenantId);

        long openProjectCount = projects.stream()
            .filter(project -> project.getStatus() != null)
            .filter(project -> !project.getStatus().equals(com.erp.backend.enums.ProjectStatus.COMPLETED))
            .count();

        return new DashboardSummary(
            customers.size(),
            projects.size(),
            openProjectCount,
            tasks.size(),
            quotes.size()
        );
    }

    public record DashboardSummary(long customerCount,
                                  long projectCount,
                                  long openProjectCount,
                                  long taskCount,
                                  long quoteCount) {
    }
}
