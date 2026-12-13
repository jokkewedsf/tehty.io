package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.ExtraWork;
import com.erp.backend.entities.InvoiceLine;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectInstalment;
import com.erp.backend.enums.BillingMode;
import com.erp.backend.services.ContractBillingService;
import com.erp.backend.services.InvoiceService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** A job's billing: mode, payment schedule, extra work and what its next invoice would contain. */
@RestController
@RequestMapping("/api/projects/{projectId}")
public class ContractBillingController {

    private final ContractBillingService billingService;
    private final InvoiceService invoiceService;
    private final CurrentTenant currentTenant;
    private final String appUrl;

    public ContractBillingController(ContractBillingService billingService, InvoiceService invoiceService,
                                     CurrentTenant currentTenant, @Value("${app.public-url:}") String appUrl) {
        this.billingService = billingService;
        this.invoiceService = invoiceService;
        this.currentTenant = currentTenant;
        this.appUrl = appUrl.replaceAll("/+$", "");
    }

    @GetMapping("/billing")
    @PreAuthorize("hasRole('OFFICE')")
    public BillingSummary billing(@CompanyId Long tenantId, @PathVariable Long projectId) {
        InvoiceService.Pending pending = invoiceService.pendingForProject(tenantId, projectId);
        List<ProjectInstalment> instalments = billingService.instalments(tenantId, projectId);
        return BillingSummary.from(pending.project(), instalments, pending.lines());
    }

    @PutMapping("/billing")
    @PreAuthorize("hasRole('OFFICE')")
    public Map<String, Object> setMode(@CompanyId Long tenantId, @PathVariable Long projectId, @RequestBody ModeRequest request) {
        Project project = billingService.setMode(tenantId, projectId, request.mode(), request.workSharePercent());
        return Map.of("mode", project.getBillingMode().name());
    }

    @PostMapping("/instalments")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<InstalmentRow> addInstalment(@CompanyId Long tenantId, @PathVariable Long projectId,
                                                       @RequestBody InstalmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(InstalmentRow.from(
            billingService.addInstalment(tenantId, projectId, request.name(), request.amount(), request.plannedDate())));
    }

    @PutMapping("/instalments/{instalmentId}")
    @PreAuthorize("hasRole('OFFICE')")
    public InstalmentRow updateInstalment(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long instalmentId,
                                          @RequestBody InstalmentRequest request) {
        return InstalmentRow.from(billingService.updateInstalment(tenantId, projectId, instalmentId, request.name(),
            request.amount(), request.plannedDate()));
    }

    @DeleteMapping("/instalments/{instalmentId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<Void> deleteInstalment(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long instalmentId) {
        billingService.deleteInstalment(tenantId, projectId, instalmentId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/instalments/{instalmentId}/invoice")
    @PreAuthorize("hasRole('OFFICE')")
    public InvoiceController.InvoiceSummary invoiceInstalment(@CompanyId Long tenantId, @PathVariable Long projectId,
                                                              @PathVariable Long instalmentId) {
        return InvoiceController.InvoiceSummary.from(invoiceService.invoiceInstalment(tenantId, projectId, instalmentId));
    }

    @GetMapping("/extra-works")
    public List<ExtraWorkRow> extraWorks(@CompanyId Long tenantId, @PathVariable Long projectId) {
        return billingService.extraWorks(tenantId, projectId).stream().map(ExtraWorkRow::from).toList();
    }

    /** Field workers record extra work on site; the office prices and sends it. */
    @PostMapping("/extra-works")
    public ResponseEntity<ExtraWorkRow> addExtraWork(@CompanyId Long tenantId, @PathVariable Long projectId,
                                                     @RequestBody ExtraWorkRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ExtraWorkRow.from(billingService.addExtraWork(tenantId, projectId,
            currentTenant.requireUser(), request.title(), request.description(), request.amount(), request.workSharePercent())));
    }

    @PutMapping("/extra-works/{workId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ExtraWorkRow updateExtraWork(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long workId,
                                        @RequestBody ExtraWorkRequest request) {
        return ExtraWorkRow.from(billingService.updateExtraWork(tenantId, projectId, workId, request.title(),
            request.description(), request.amount(), request.workSharePercent()));
    }

    @DeleteMapping("/extra-works/{workId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<Void> deleteExtraWork(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long workId) {
        billingService.deleteExtraWork(tenantId, projectId, workId);
        return ResponseEntity.noContent().build();
    }

    /** A link the customer opens to approve or reject the extra work. */
    @PostMapping("/extra-works/{workId}/share")
    @PreAuthorize("hasRole('OFFICE')")
    public Map<String, String> shareExtraWork(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long workId) {
        ExtraWork work = billingService.shareExtraWork(tenantId, projectId, workId);
        String base = appUrl.isBlank() ? ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString() : appUrl;
        return Map.of("link", base + "/lisatyo/?t=" + work.getApprovalToken());
    }

    @PostMapping("/extra-works/{workId}/decision")
    @PreAuthorize("hasRole('OFFICE')")
    public ExtraWorkRow recordDecision(@CompanyId Long tenantId, @PathVariable Long projectId, @PathVariable Long workId,
                                       @RequestBody DecisionRequest request) {
        return ExtraWorkRow.from(billingService.recordDecision(tenantId, projectId, workId, "APPROVED".equals(request.decision()), request.name()));
    }

    public record ModeRequest(BillingMode mode, Integer workSharePercent) { }

    public record InstalmentRequest(String name, BigDecimal amount, LocalDate plannedDate) { }

    public record ExtraWorkRequest(String title, String description, BigDecimal amount, Integer workSharePercent) { }

    public record DecisionRequest(String decision, String name) { }

    public record InstalmentRow(Long id, int position, String name, BigDecimal amount, LocalDate plannedDate,
                                Long invoiceId, String invoiceNumber) {
        static InstalmentRow from(ProjectInstalment instalment) {
            return new InstalmentRow(instalment.getId(), instalment.getPosition(), instalment.getName(), instalment.getAmount(),
                instalment.getPlannedDate(), instalment.getInvoice() == null ? null : instalment.getInvoice().getId(),
                instalment.getInvoice() == null ? null : instalment.getInvoice().getNumber());
        }
    }

    public record ExtraWorkRow(Long id, String title, String description, BigDecimal amount, int workSharePercent, String status,
                               boolean shared, String decisionName, LocalDateTime decidedAt, String createdBy,
                               LocalDateTime createdAt, String invoiceNumber) {
        static ExtraWorkRow from(ExtraWork work) {
            return new ExtraWorkRow(work.getId(), work.getTitle(), work.getDescription(), work.getAmount(), work.getWorkSharePercent(),
                work.getStatus().name(), work.getApprovalToken() != null, work.getDecisionName(), work.getDecidedAt(),
                work.getCreatedBy() == null ? null : work.getCreatedBy().getFirstName() + " " + work.getCreatedBy().getLastName(),
                work.getCreatedAt(), work.getInvoice() == null ? null : work.getInvoice().getNumber());
        }
    }

    public record LinePreview(String kind, String description, BigDecimal quantity, String unit, BigDecimal unitPrice, BigDecimal amount) {
        static LinePreview from(InvoiceLine line) {
            return new LinePreview(line.getKind().name(), line.getDescription(), line.getQuantity(), line.getUnit(),
                line.getUnitPrice(), line.getAmount());
        }
    }

    public record BillingSummary(String mode, Integer workSharePercent, List<InstalmentRow> instalments, BigDecimal contractTotal,
                                 BigDecimal instalmentsInvoiced, List<LinePreview> nextInvoice, BigDecimal nextInvoiceNet) {
        static BillingSummary from(Project project, List<ProjectInstalment> instalments, List<InvoiceLine> pending) {
            BigDecimal contract = instalments.stream().map(ProjectInstalment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal invoiced = instalments.stream().filter(item -> item.getInvoice() != null)
                .map(ProjectInstalment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal next = pending.stream().map(InvoiceLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new BillingSummary(project.getBillingMode().name(), project.getWorkSharePercent(),
                instalments.stream().map(InstalmentRow::from).toList(), contract, invoiced,
                pending.stream().map(LinePreview::from).toList(), next);
        }
    }
}
