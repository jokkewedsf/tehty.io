package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Project;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.services.ProjectBudgetService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** Company-wide figures for admins. */
@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasRole('OFFICE')")
public class ReportController {

    private final ProjectRepository projectRepository;
    private final ProjectBudgetService budgetService;

    public ReportController(ProjectRepository projectRepository, ProjectBudgetService budgetService) {
        this.projectRepository = projectRepository;
        this.budgetService = budgetService;
    }

    /** Every job's cost budget, actual costs, invoicing and margin so far; amounts without VAT. */
    @GetMapping("/jobs")
    @Transactional(readOnly = true)
    public List<JobReport> jobs(@CompanyId Long tenantId) {
        return projectRepository.findByTenantId(tenantId).stream()
            .map(project -> JobReport.from(project, budgetService.report(tenantId, project.getId())))
            .sorted(Comparator.comparing(JobReport::code, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
    }

    public record JobReport(Long projectId, String code, String name, String clientName, String status,
                            BigDecimal budgetTotal, BigDecimal actualTotal, BigDecimal invoicedNet, BigDecimal marginToDate,
                            Integer usedPercent, BigDecimal hours) {
        static JobReport from(Project project, ProjectBudgetService.CostReport report) {
            BigDecimal hours = report.lines().stream().map(ProjectBudgetService.LineReport::actualHours)
                .reduce(report.unbookedHours(), BigDecimal::add);
            return new JobReport(project.getId(), project.getCode(), project.getName(), project.getClientName(),
                project.getStatus() == null ? null : project.getStatus().name(), report.budgetTotal(), report.actualTotal(),
                report.invoicedNet(), report.marginToDate(), report.usedPercent(), hours);
        }
    }
}
