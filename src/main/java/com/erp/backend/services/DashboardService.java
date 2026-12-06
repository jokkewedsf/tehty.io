package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Task;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DashboardService {

    private final CustomerRepository customerRepository;
    private final ProjectRepository projectRepository;
    private final TaskRepository taskRepository;
    private final QuoteRepository quoteRepository;
    private final TenantRepository tenantRepository;
    private final InvoiceRepository invoiceRepository;
    private final TimesheetEntryRepository timesheetEntryRepository;

    public DashboardService(CustomerRepository customerRepository,
                           ProjectRepository projectRepository,
                           TaskRepository taskRepository,
                           QuoteRepository quoteRepository,
                           TenantRepository tenantRepository,
                           InvoiceRepository invoiceRepository,
                           TimesheetEntryRepository timesheetEntryRepository) {
        this.customerRepository = customerRepository;
        this.projectRepository = projectRepository;
        this.taskRepository = taskRepository;
        this.quoteRepository = quoteRepository;
        this.tenantRepository = tenantRepository;
        this.invoiceRepository = invoiceRepository;
        this.timesheetEntryRepository = timesheetEntryRepository;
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

        var tenant = tenantRepository.findById(tenantId).orElse(null);
        var invoices = invoiceRepository.findByTenantId(tenantId);
        var invoicedProjects = invoices.stream()
            .filter(invoice -> invoice.getProject() != null && invoice.getStatus() != InvoiceStatus.DRAFT)
            .map(invoice -> invoice.getProject().getId())
            .collect(java.util.stream.Collectors.toSet());
        java.math.BigDecimal unbilled = timesheetEntryRepository.findByTenantId(tenantId).stream()
            .filter(entry -> entry.getProject() == null || !invoicedProjects.contains(entry.getProject().getId()))
            .map(entry -> entry.getTotalHours() == null ? java.math.BigDecimal.ZERO : entry.getTotalHours())
            .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long overdue = invoices.stream().filter(invoice -> invoice.getStatus() == InvoiceStatus.OVERDUE
            || (invoice.getStatus() == InvoiceStatus.SENT && invoice.getDueDate() != null && invoice.getDueDate().isBefore(java.time.LocalDate.now()))).count();
        return new DashboardSummary(
            customers.size(),
            projects.size(),
            openProjectCount,
            tasks.size(),
            quotes.size(),
            tenant == null ? FinnishMoney.SELLER_NAME : tenant.getName(),
            tenant == null || tenant.getBusinessId() == null ? FinnishMoney.SELLER_BUSINESS_ID : tenant.getBusinessId(),
            projects.stream().filter(project -> project.getStatus() == ProjectStatus.ACTIVE).count(),
            unbilled,
            quotes.stream().filter(quote -> quote.getStatus() == QuoteStatus.DRAFT || quote.getStatus() == QuoteStatus.SENT).count(),
            overdue
        );
    }

    public record DashboardSummary(long customerCount,
                                  long projectCount,
                                  long openProjectCount,
                                  long taskCount,
                                  long quoteCount,
                                  String companyName,
                                  String businessId,
                                  long todayJobCount,
                                  java.math.BigDecimal unbilledHours,
                                  long openQuoteCount,
                                  long overdueInvoiceCount) {
    }
}
