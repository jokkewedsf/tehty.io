package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.InvoiceService;
import com.erp.backend.services.ProjectBudgetService;
import com.erp.backend.services.TimesheetService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/projects")
@PreAuthorize("hasRole('TECHNICIAN')")
public class ProjectController {

    /** Visit notifications to the technician's phone (native app). */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.push.PushService push;


    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private final ProjectRepository projectRepository;
    private final TenantRepository tenantRepository;
    private final TimesheetService timesheetService;
    private final MaterialRepository materialRepository;
    private final JobMaterialRepository jobMaterialRepository;
    private final InvoiceService invoiceService;
    private final ObjectMapper objectMapper;
    private final ProjectBudgetService budgetService;

    public ProjectController(ProjectRepository projectRepository, TenantRepository tenantRepository,
                             TimesheetService timesheetService, MaterialRepository materialRepository,
                             JobMaterialRepository jobMaterialRepository, InvoiceService invoiceService,
                             ObjectMapper objectMapper, ProjectBudgetService budgetService) {
        this.projectRepository = projectRepository;
        this.tenantRepository = tenantRepository;
        this.timesheetService = timesheetService;
        this.materialRepository = materialRepository;
        this.jobMaterialRepository = jobMaterialRepository;
        this.invoiceService = invoiceService;
        this.objectMapper = objectMapper;
        this.budgetService = budgetService;
    }

    @GetMapping
    public ResponseEntity<List<ProjectSummary>> listProjects(@CompanyId Long tenantId) {
        // Statuses the company hides from field workers (Asetukset > Työt), e.g. finished or cancelled jobs.
        var user = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        boolean technician = user instanceof com.erp.backend.entities.User u && u.getRole() == com.erp.backend.enums.Role.TECHNICIAN;
        var settings = companySettings.get(tenantId);
        java.util.Set<String> hidden = technician ? new java.util.HashSet<>(settings.jobs().hiddenFromTechnicians()) : java.util.Set.of();
        // Käyttöoikeudet: a field worker may be limited to the jobs scheduled for them.
        Long onlyFor = technician && !settings.permissions().techSeeAllJobs() ? ((com.erp.backend.entities.User) user).getId() : null;
        return ResponseEntity.ok(projectRepository.findByTenantId(tenantId).stream()
            .filter((p) -> p.getStatus() == null || !hidden.contains(p.getStatus().name()))
            .filter((p) -> onlyFor == null || onlyFor.equals(p.getTechnicianId()))
            .map(this::toSummary)
            .collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<ProjectSummary> createProject(@CompanyId Long tenantId,
                                                        @RequestBody CreateProjectRequest request) {
        if (currentTechnician() != null && !companySettings.get(tenantId).permissions().techCreateJobs()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Uudet työt luo toimisto.");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        Project project = new Project();
        project.setTenant(tenant);
        project.setName(request.name());
        project.setClientName(request.clientName());
        linkCustomer(tenantId, project, request.customerId(), true);
        applyGrouping(tenantId, project, request);
        project.setCode(com.erp.backend.services.ProjectNumbers.next(projectRepository.findByTenantId(tenantId)));
        project.setSiteAddress(request.siteAddress());
        applySite(tenantId, project, request.siteId());
        project.setDescription(request.description());
        project.setStatus(request.status() == null ? ProjectStatus.PLANNING : ProjectStatus.valueOf(request.status().toUpperCase()));
        project.setStartDate(request.startDate() == null ? LocalDate.now() : request.startDate());
        project.setEndDate(request.endDate() == null ? LocalDate.now().plusDays(90) : request.endDate());
        project.setBudget(request.budget() == null ? BigDecimal.ZERO : request.budget());
        project.setRealizedCost(BigDecimal.ZERO);
        project.setProgressPercent(BigDecimal.ZERO);
        projectDetails.apply(tenantId, project, request.details());
        return ResponseEntity.ok(toSummary(projectRepository.save(project)));
    }

    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectSummary> getProject(@CompanyId Long tenantId,
                                                     @PathVariable Long projectId) {
        var me = currentTechnician();
        boolean limited = me != null && !companySettings.get(tenantId).permissions().techSeeAllJobs();
        return projectRepository.findByIdAndTenantId(projectId, tenantId)
            .filter(project -> !limited || me.getId().equals(project.getTechnicianId()))
            .map(project -> ResponseEntity.ok(toSummary(project)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{projectId}")
    public ResponseEntity<ProjectSummary> updateProject(@CompanyId Long tenantId,
                                                        @PathVariable Long projectId,
                                                        @RequestBody CreateProjectRequest request) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        if (request.name() != null && !request.name().isBlank()) project.setName(request.name().trim());
        if (request.clientName() != null && !request.clientName().isBlank()) project.setClientName(request.clientName().trim());
        if (request.customerId() != null) linkCustomer(tenantId, project, request.customerId(), false);
        applyGrouping(tenantId, project, request);
        applySite(tenantId, project, request.siteId());
        if (request.status() != null && !request.status().isBlank()) changeStatus(project, ProjectStatus.valueOf(request.status().toUpperCase()));
        if (request.siteAddress() != null) project.setSiteAddress(request.siteAddress());
        if (request.description() != null) project.setDescription(request.description());
        if (request.budget() != null) project.setBudget(request.budget());
        if (request.progressPercent() != null) project.setProgressPercent(request.progressPercent());
        if (request.startDate() != null) project.setStartDate(request.startDate());
        if (request.endDate() != null) project.setEndDate(request.endDate());
        projectDetails.apply(tenantId, project, request.details());
        return ResponseEntity.ok(toSummary(projectRepository.save(project)));
    }

    @PutMapping("/{projectId}/schedule")
    public ResponseEntity<ProjectSummary> schedule(@CompanyId Long tenantId,
                                                   @PathVariable Long projectId,
                                                   @RequestBody ScheduleRequest request) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        boolean changed = request.technicianId() != null && request.scheduledStart() != null
            && (!request.technicianId().equals(project.getTechnicianId()) || !request.scheduledStart().equals(project.getScheduledStart()));
        boolean wasTheirs = request.technicianId() != null && request.technicianId().equals(project.getTechnicianId());
        if (changed) {
            String when = request.scheduledStart().format(java.time.format.DateTimeFormatter.ofPattern("d.M. 'klo' H.mm"));
            push.notify(tenantId, java.util.List.of(request.technicianId()), wasTheirs ? "Käynti muuttui" : "Uusi käynti",
                project.getName() + ", " + when + (project.getSiteAddress() != null ? ", " + project.getSiteAddress() : ""),
                java.util.Map.of("type", "visit", "jobId", String.valueOf(project.getId())));
        }
        project.setTechnicianId(request.technicianId());
        project.setScheduledStart(request.scheduledStart());
        project.setScheduledEnd(request.scheduledEnd());
        if (request.visitStatus() != null && !request.visitStatus().isBlank()) project.setVisitStatus(request.visitStatus());
        return ResponseEntity.ok(toSummary(projectRepository.save(project)));
    }

    @PutMapping("/{projectId}/sheet")
    public ResponseEntity<ProjectSummary> sheet(@CompanyId Long tenantId,
                                                @PathVariable Long projectId,
                                                @RequestBody SheetRequest request) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        if (request.fieldNotes() != null) project.setFieldNotes(request.fieldNotes());
        if (request.checklist() != null) project.setChecklistJson(writeJson(request.checklist()));
        if (request.photos() != null) project.setPhotosJson(writeJson(request.photos()));
        if (request.signatureName() != null) project.setSignatureName(request.signatureName());
        if (request.signatureData() != null) project.setSignatureData(request.signatureData());
        if (request.signedAt() != null && !request.signedAt().isBlank()) project.setSignedAt(parseStamp(request.signedAt()));
        if (request.visitStatus() != null && !request.visitStatus().isBlank()) project.setVisitStatus(request.visitStatus());
        if (request.status() != null && !request.status().isBlank()) changeStatus(project, ProjectStatus.valueOf(request.status().toUpperCase()));
        if (request.progressPercent() != null) project.setProgressPercent(request.progressPercent());
        return ResponseEntity.ok(toSummary(projectRepository.save(project)));
    }

    @GetMapping("/{projectId}/materials")
    public ResponseEntity<List<JobMaterialLine>> listMaterials(@CompanyId Long tenantId,
                                                               @PathVariable Long projectId) {
        projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        return ResponseEntity.ok(jobMaterialRepository.findByProjectAndTenant(projectId, tenantId).stream()
            .map(JobMaterialLine::from).collect(Collectors.toList()));
    }

    @PostMapping("/{projectId}/materials")
    public ResponseEntity<JobMaterialLine> addMaterial(@CompanyId Long tenantId,
                                                       @PathVariable Long projectId,
                                                       @RequestBody AddMaterialRequest request) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        Material material = materialRepository.findByIdAndTenantId(request.materialId(), tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Materiaalia ei löydy"));
        JobMaterial line = new JobMaterial();
        line.setTenant(project.getTenant());
        line.setProject(project);
        line.setMaterial(material);
        line.setQuantity(request.quantity() == null ? BigDecimal.ONE : request.quantity());
        line.setUnitPrice(priceRules.priceFor(tenantId, project.getCustomer(), material));
        line.setUnitCost(material.getPurchasePrice());
        line.setBudgetLine(budgetService.lineOrNull(tenantId, projectId, request.budgetLineId()));
        material.setStockQuantity(material.getStockQuantity().subtract(line.getQuantity()));
        materialRepository.save(material);
        JobMaterial saved = jobMaterialRepository.save(line);
        // Varasto: take it from the chosen place (the van) and log it against the job.
        var principal = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        stock.usedOnJob(principal instanceof com.erp.backend.entities.User u ? u : null, tenantId, material.getId(), request.locationId(), line.getQuantity(), projectId);
        return ResponseEntity.ok(JobMaterialLine.from(saved));
    }

    @PostMapping("/{projectId}/invoices")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<InvoiceController.InvoiceSummary> invoiceProject(@CompanyId Long tenantId,
                                                                           @PathVariable Long projectId) {
        return ResponseEntity.ok(InvoiceController.InvoiceSummary.from(invoiceService.generateFromProject(tenantId, projectId)));
    }

    public record CreateProjectRequest(String name,
                                       String clientName,
                                       BigDecimal budget,
                                       BigDecimal progressPercent,
                                       LocalDate startDate,
                                       LocalDate endDate,
                                       String status,
                                       String siteAddress,
                                       String description,
                                       Long customerId,
                                       String division,
                                       String category,
                                       Long siteId,
                                       com.erp.backend.jobs.ProjectDetails.Details details) {
    }

    public record AddMaterialRequest(Long materialId, BigDecimal quantity, Long budgetLineId, Long locationId) {
    }

    public record JobMaterialLine(Long id, Long projectId, Long materialId, String name, String sku,
                                  BigDecimal quantity, BigDecimal unitPrice, Long budgetLineId, String budgetLineCode) {
        static JobMaterialLine from(JobMaterial line) {
            return new JobMaterialLine(line.getId(), line.getProject().getId(), line.getMaterial().getId(),
                line.getMaterial().getName(), line.getMaterial().getSku(), line.getQuantity(), line.getUnitPrice(),
                line.getBudgetLine() == null ? null : line.getBudgetLine().getId(),
                line.getBudgetLine() == null ? null : line.getBudgetLine().getCode());
        }
    }

    public record ScheduleRequest(Long technicianId, LocalDateTime scheduledStart, LocalDateTime scheduledEnd, String visitStatus) {}

    public record SheetRequest(String fieldNotes, List<ChecklistItem> checklist, List<JobPhoto> photos,
                               String signatureName, String signatureData, String signedAt,
                               String visitStatus, String status, BigDecimal progressPercent) {}

    public record ChecklistItem(String id, String label, boolean done) {}

    public record JobPhoto(String id, String kind, String dataUrl, String createdAt) {}

    public record ProjectSummary(Long id, String code, String name, String clientName, Long customerId, String status,
                                 LocalDate startDate, LocalDate endDate,
                                 BigDecimal budget, BigDecimal progressPercent, String siteAddress, String description,
                                 Long technicianId, LocalDateTime scheduledStart, LocalDateTime scheduledEnd,
                                 String visitStatus, String fieldNotes, List<ChecklistItem> checklist, List<JobPhoto> photos,
                                 String signatureName, String signatureData, LocalDateTime signedAt,
                                 Long parentId, String parentCode, String parentName, String division, String category,
                                 LocalDateTime updatedAt, String updatedByName, Long siteId, Long contractId,
                                 com.erp.backend.jobs.ProjectDetails.Details details) {}

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.contracts.ServiceContracts serviceContracts;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.jobs.ProjectDetails projectDetails;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.stock.Stock stock;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.pricing.PriceRules priceRules;

    /** Kohde: the job's site must be one of the company's; its address fills an empty site address. */
    private void applySite(Long tenantId, Project project, Long siteId) {
        if (siteId == null) return;
        var site = serviceContracts.site(tenantId, siteId);
        project.setSiteId(site.id());
        if (project.getSiteAddress() == null || project.getSiteAddress().isBlank()) {
            project.setSiteAddress(String.join(", ", java.util.stream.Stream.of(site.address(),
                String.join(" ", java.util.stream.Stream.of(site.postalCode(), site.city()).filter(java.util.Objects::nonNull).toList()))
                .filter((v) -> v != null && !v.isBlank()).toList()));
        }
    }

    /** The signed-in field worker, or null for anyone else. */
    private static com.erp.backend.entities.User currentTechnician() {
        var principal = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return principal instanceof com.erp.backend.entities.User u && u.getRole() == com.erp.backend.enums.Role.TECHNICIAN ? u : null;
    }

    private ProjectSummary toSummary(Project project) {
        return new ProjectSummary(project.getId(), project.getCode(), project.getName(), project.getClientName(),
            project.getCustomer() == null ? null : project.getCustomer().getId(),
            project.getStatus() == null ? null : project.getStatus().name(), project.getStartDate(),
            project.getEndDate(), project.getBudget(), project.getProgressPercent(),
            project.getSiteAddress(), project.getDescription(), project.getTechnicianId(),
            project.getScheduledStart(), project.getScheduledEnd(), project.getVisitStatus(), project.getFieldNotes(),
            readJson(project.getChecklistJson(), new TypeReference<List<ChecklistItem>>() {}),
            readJson(project.getPhotosJson(), new TypeReference<List<JobPhoto>>() {}),
            project.getSignatureName(), project.getSignatureData(), project.getSignedAt(),
            project.getParent() == null ? null : project.getParent().getId(),
            project.getParent() == null ? null : project.getParent().getCode(),
            project.getParent() == null ? null : project.getParent().getName(), project.getDivision(), project.getCategory(),
            project.getUpdatedAt(), project.getUpdatedByName(), project.getSiteId(), project.getContractId(),
            com.erp.backend.jobs.ProjectDetails.of(project));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Kenttäkirjaus ei kelpaa");
        }
    }

    private <T> List<T> readJson(String json, TypeReference<List<T>> type) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private LocalDateTime parseStamp(String value) {
        String stamp = value.endsWith("Z") ? value.substring(0, value.length() - 1) : value;
        if (stamp.length() > 19) stamp = stamp.substring(0, 19);
        return LocalDateTime.parse(stamp);
    }

    @GetMapping("/{projectId}/profitability")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<ProjectProfitability> profitability(@CompanyId Long tenantId,
                                                              @PathVariable Long projectId) {
        Project project = projectRepository.findByIdAndTenantId(projectId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Työtä ei löydy"));
        var entries = timesheetService.findByProject(tenantId, projectId);
        BigDecimal actualHours = entries.stream().map(entry -> entry.getTotalHours() == null ? BigDecimal.ZERO : entry.getTotalHours())
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal laborRevenue = entries.stream().map(entry -> entry.getWorkType() == null ? BigDecimal.ZERO
            : entry.getTotalHours().multiply(entry.getWorkType().getHourlyRate()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal laborCost = entries.stream().map(entry -> entry.getWorkType() == null ? BigDecimal.ZERO
            : entry.getTotalHours().multiply(entry.getWorkType().getCostRate()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal grossProfit = laborRevenue.subtract(laborCost);
        return ResponseEntity.ok(new ProjectProfitability(project.getId(), project.getBudget(), actualHours,
            laborRevenue, laborCost, grossProfit, project.getBudget().subtract(laborCost)));
    }

    public record ProjectProfitability(Long projectId, BigDecimal budget, BigDecimal actualHours,
                                       BigDecimal laborRevenue, BigDecimal laborCost,
                                       BigDecimal grossProfit, BigDecimal remainingBudget) { }

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.repositories.CustomerRepository customerRepository;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;

    /** Division and calendar category must be ones in the company settings; an empty text clears them. */
    private void applyGrouping(Long tenantId, Project project, CreateProjectRequest request) {
        if (request.division() == null && request.category() == null) return;
        var settings = companySettings.get(tenantId);
        if (request.division() != null) {
            String d = request.division().strip();
            if (!d.isEmpty() && !settings.jobs().divisions().contains(d)) throw new IllegalArgumentException("Toimialaa ei ole asetuksissa");
            project.setDivision(d.isEmpty() ? null : d);
        }
        if (request.category() != null) {
            String c = request.category().strip();
            if (!c.isEmpty() && settings.calendar().categories().stream().noneMatch((x) -> x.name().equals(c))) throw new IllegalArgumentException("Luokkaa ei ole asetuksissa");
            project.setCategory(c.isEmpty() ? null : c);
        }
    }

    /**
     * Links the job to a customer of the same company (0 unlinks). Without an id, a new job is linked when its
     * client name matches exactly one customer, so jobs made from the job form reach the customer's email.
     */
    private void linkCustomer(Long tenantId, Project project, Long customerId, boolean byName) {
        if (customerId != null) {
            if (customerId == 0) {
                project.setCustomer(null);
                return;
            }
            com.erp.backend.entities.Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
            project.setCustomer(customer);
            if (project.getClientName() == null || project.getClientName().isBlank()) project.setClientName(customer.getName());
        } else if (byName && project.getClientName() != null && !project.getClientName().isBlank()) {
            List<com.erp.backend.entities.Customer> same = customerRepository.findByTenantId(tenantId).stream()
                .filter((c) -> c.getName() != null && c.getName().strip().equalsIgnoreCase(project.getClientName().strip())).toList();
            if (same.size() == 1) project.setCustomer(same.get(0));
        }
    }

    /** Sets the status; reaching COMPLETED sends the job.completed webhook. */
    private void changeStatus(Project project, ProjectStatus status) {
        if (status == ProjectStatus.COMPLETED && project.getStatus() != ProjectStatus.COMPLETED) webhookEvents.jobCompleted(project);
        project.setStatus(status);
    }
}
