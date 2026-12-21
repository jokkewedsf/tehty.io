package com.erp.backend.jobs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.ExtraWork;
import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.JobMaterial;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.ProjectInstalment;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.entities.Task;
import com.erp.backend.entities.TimesheetEntry;
import com.erp.backend.entities.User;
import com.erp.backend.enums.BillingMode;
import com.erp.backend.enums.ExtraWorkStatus;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.enums.ProjectStatus;
import com.erp.backend.enums.Role;
import com.erp.backend.enums.TaskStatus;
import com.erp.backend.repositories.ExtraWorkRepository;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.ProjectInstalmentRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.PurchaseAllocationRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.ProjectNumbers;

/**
 * Everything on a job's hub page: contacts, sub-jobs, site diary, sign-offs, complaints, manual
 * costs, files, billing status and profitability, and the counts shown on the hub's tiles.
 * <p>
 * Who may do what: everyone in the company sees a job's contacts, files, diary, sign-offs and
 * complaints, and everyone except read-only users adds to them. Office users (owner, office) change
 * contacts and complaints' status, add sub-jobs and costs, mark work billed, and delete what others
 * added. Money (billing status, profitability, costs) is shown to those who see office data.
 */
@Service
public class JobHub {

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.push.PushService push;


    /** Field-injected so the constructor stays as it was. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.workforce.Workforce workforce;


    public static final long MAX_FILE_BYTES = 15L * 1024 * 1024;
    private static final Set<String> SIGNOFF_KINDS = Set.of("HANDOVER", "INSPECTION", "EXTRA_WORK", "OTHER");
    private static final Set<String> COMPLAINT_STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED", "REJECTED");
    private static final Set<String> COST_TYPES = Set.of("LABOUR", "MATERIAL", "SUBCONTRACT", "EQUIPMENT", "OTHER");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProjectRepository projects;
    private final JobContactRepository contacts;
    private final JobDiaryRepository diary;
    private final JobSignoffRepository signoffs;
    private final JobComplaintRepository complaints;
    private final JobCostRepository costs;
    private final JobFileRepository files;
    private final TimesheetEntryRepository timesheets;
    private final JobMaterialRepository materials;
    private final PurchaseAllocationRepository purchases;
    private final ExtraWorkRepository extraWorks;
    private final ProjectInstalmentRepository instalments;
    private final InvoiceRepository invoices;
    private final TaskRepository tasks;
    private final AuditService audit;
    private final long companyQuotaBytes;
    private final com.erp.backend.forms.JobFormRepository jobFormRows;
    private final FormCounts jobForms;
    private final java.util.function.ToIntFunction<Long> openOrders;

    public JobHub(ProjectRepository projects, JobContactRepository contacts, JobDiaryRepository diary, JobSignoffRepository signoffs,
                  JobComplaintRepository complaints, JobCostRepository costs, JobFileRepository files,
                  TimesheetEntryRepository timesheets, JobMaterialRepository materials, PurchaseAllocationRepository purchases,
                  ExtraWorkRepository extraWorks, ProjectInstalmentRepository instalments, InvoiceRepository invoices,
                  TaskRepository tasks, AuditService audit,
                  @Value("${app.files.company-quota-bytes:5368709120}") long companyQuotaBytes,
                  com.erp.backend.forms.JobFormRepository jobFormRows,
                  com.erp.backend.orders.PurchaseOrderRepository orderRows) {
        this.jobFormRows = jobFormRows;
        this.openOrders = (projectId) -> (int) orderRows.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
            .filter((order) -> Set.of("DRAFT", "SENT", "CONFIRMED").contains(order.getStatus())).count();
        this.jobForms = (projectId) -> {
            var rows = jobFormRows.findByProjectIdOrderByCreatedAtDesc(projectId);
            return new int[] {(int) rows.stream().filter((row) -> row.getStatus().equals("DONE")).count(), rows.size()};
        };
        this.projects = projects;
        this.contacts = contacts;
        this.diary = diary;
        this.signoffs = signoffs;
        this.complaints = complaints;
        this.costs = costs;
        this.files = files;
        this.timesheets = timesheets;
        this.materials = materials;
        this.purchases = purchases;
        this.extraWorks = extraWorks;
        this.instalments = instalments;
        this.invoices = invoices;
        this.tasks = tasks;
        this.audit = audit;
        this.companyQuotaBytes = companyQuotaBytes;
    }

    // ---- views -------------------------------------------------------------------------------

    public record ContactView(Long id, String name, String role, String phone, String email) {
    }

    public record SubJobView(Long id, String code, String name, String status, BigDecimal progressPercent) {
    }

    public record DiaryView(Long id, LocalDate date, String weather, String workers, String workDone, String deviations,
                            String authorName, Instant updatedAt) {
    }

    public record DiarySuggestion(LocalDate date, String workers, BigDecimal hours, String workDone, String materials) {
    }

    public record SignoffView(Long id, String kind, String description, String signerName, String signatureData, Instant signedAt,
                              String recordedByName) {
    }

    public record ComplaintView(Long id, String title, String description, String status, String source, String reporterName,
                                String reporterContact, String resolution, Instant createdAt, Instant resolvedAt,
                                List<JobFileRepository.Info> files) {
    }

    public record CostView(Long id, LocalDate date, String costType, String description, BigDecimal amount) {
    }

    /** One part of the billing status: how much of its sales value has been billed. */
    public record BillingPart(String key, String label, BigDecimal total, BigDecimal billed, Integer percent) {
    }

    /** {@code state}: NOTHING (no billable work yet), TO_BILL, or BILLED (all billed). */
    public record BillingStatus(String state, String billingMode, LocalDate lastInvoiceDate, BigDecimal unbilled, Integer percent,
                                List<BillingPart> parts) {
    }

    public record CostPart(String key, String label, BigDecimal amount, Integer percent) {
    }

    /**
     * {@code value}: the contract (fixed price: payment schedule plus approved extra work) or the sales
     * value of everything done (time and material). {@code margin} = value − costs.
     */
    public record Economy(BigDecimal value, BigDecimal invoiced, BigDecimal costs, BigDecimal margin, Integer marginPercent,
                          List<CostPart> parts, boolean includesSubJobs, int subJobs) {
    }

    /** The numbers on the hub's tiles. Money fields are null for users who do not see office data. */
    public record Summary(int contacts, int subJobs, int files, int diaryEntries, int signoffs, int complaintsOpen,
                          int tasksDone, int tasksTotal, BigDecimal unbilled, Integer marginPercent, String billingState,
                          int formsDone, int formsTotal, int ordersOpen) {
    }

    // ---- contacts ----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ContactView> contacts(User user, Long projectId) {
        project(user, projectId);
        return contacts.findByProjectIdOrderByPositionAscIdAsc(projectId).stream().map(JobHub::view).toList();
    }

    public record ContactInput(String name, String role, String phone, String email) {
    }

    @Transactional
    public ContactView saveContact(User user, Long projectId, Long contactId, ContactInput input) {
        requireWriter(user);
        project(user, projectId);
        JobRows.Contact contact = contactId == null ? new JobRows.Contact()
            : contacts.findById(contactId).filter((row) -> row.getProjectId().equals(projectId)).orElseThrow(() -> notFound("Yhteyshenkilöä ei löydy."));
        if (contactId != null) requireOffice(user);
        contact.setTenantId(user.getTenant().getId());
        contact.setProjectId(projectId);
        contact.setName(required(input.name(), 120, "Nimi"));
        contact.setRole(optional(input.role(), 80, "Rooli"));
        contact.setPhone(optional(input.phone(), 40, "Puhelin"));
        String email = optional(input.email(), 320, "Sähköposti");
        if (email != null && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw bad("Tarkista sähköpostiosoite.");
        contact.setEmail(email);
        if (contactId == null) contact.setPosition(contacts.findByProjectIdOrderByPositionAscIdAsc(projectId).size());
        return view(contacts.save(contact));
    }

    @Transactional
    public void deleteContact(User user, Long projectId, Long contactId) {
        requireOffice(user);
        project(user, projectId);
        contacts.findById(contactId).filter((row) -> row.getProjectId().equals(projectId)).ifPresent(contacts::delete);
    }

    // ---- sub-jobs ----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SubJobView> subJobs(User user, Long projectId) {
        project(user, projectId);
        return children(user, projectId).stream()
            .map((child) -> new SubJobView(child.getId(), child.getCode(), child.getName(), child.getStatus().name(), child.getProgressPercent()))
            .toList();
    }

    /** A sub-job gets the main job's customer, address and billing mode. Sub-jobs do not nest. */
    @Transactional
    public SubJobView addSubJob(User user, Long projectId, String name) {
        requireOffice(user);
        Project parent = project(user, projectId);
        if (parent.getParent() != null) throw bad("Alatyölle ei voi lisätä omia alatöitä.");
        Project child = new Project();
        child.setTenant(parent.getTenant());
        child.setParent(parent);
        child.setName(required(name, 255, "Nimi"));
        child.setClientName(parent.getClientName());
        child.setCustomer(parent.getCustomer());
        child.setSiteAddress(parent.getSiteAddress());
        child.setBillingMode(parent.getBillingMode());
        child.setCode(ProjectNumbers.next(projects.findByTenantId(user.getTenant().getId())));
        child.setStatus(ProjectStatus.PLANNING);
        child.setStartDate(LocalDate.now());
        child.setEndDate(parent.getEndDate() == null ? LocalDate.now().plusDays(30) : parent.getEndDate());
        child.setBudget(BigDecimal.ZERO);
        child.setRealizedCost(BigDecimal.ZERO);
        child.setProgressPercent(BigDecimal.ZERO);
        projects.save(child);
        return new SubJobView(child.getId(), child.getCode(), child.getName(), child.getStatus().name(), child.getProgressPercent());
    }

    // ---- site diary --------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<DiaryView> diary(User user, Long projectId) {
        project(user, projectId);
        return diary.findByProjectIdOrderByEntryDateDesc(projectId).stream().map(JobHub::view).toList();
    }

    public record DiaryInput(LocalDate date, String weather, String workers, String workDone, String deviations) {
    }

    /** One entry per day: saving a day that already has one updates it. */
    @Transactional
    public DiaryView saveDiary(User user, Long projectId, DiaryInput input) {
        requireWriter(user);
        project(user, projectId);
        LocalDate date = input.date() == null ? LocalDate.now() : input.date();
        if (date.isAfter(LocalDate.now().plusDays(1))) throw bad("Päiväkirjaan ei voi kirjata tulevia päiviä.");
        JobRows.DiaryEntry entry = diary.findByProjectIdAndEntryDate(projectId, date).orElseGet(JobRows.DiaryEntry::new);
        entry.setTenantId(user.getTenant().getId());
        entry.setProjectId(projectId);
        entry.setEntryDate(date);
        entry.setWeather(optional(input.weather(), 200, "Sää"));
        entry.setWorkers(optional(input.workers(), 500, "Työntekijät"));
        entry.setWorkDone(optional(input.workDone(), 4000, "Tehdyt työt"));
        entry.setDeviations(optional(input.deviations(), 4000, "Poikkeamat"));
        if (entry.getWorkDone() == null && entry.getDeviations() == null) throw bad("Kirjoita tehdyt työt tai poikkeamat.");
        entry.setAuthorId(user.getId());
        entry.setAuthorName(name(user));
        entry.setUpdatedAt(Instant.now());
        return view(diary.save(entry));
    }

    @Transactional
    public void deleteDiary(User user, Long projectId, Long entryId) {
        requireWriter(user);
        project(user, projectId);
        diary.findById(entryId).filter((row) -> row.getProjectId().equals(projectId)).ifPresent((row) -> {
            if (!Objects.equals(row.getAuthorId(), user.getId())) requireOffice(user);
            diary.delete(row);
        });
    }

    /** A starting point for the day's entry from what was logged that day: who worked, hours, notes and materials. */
    @Transactional(readOnly = true)
    public DiarySuggestion suggestDiary(User user, Long projectId, LocalDate date) {
        project(user, projectId);
        LocalDate day = date == null ? LocalDate.now() : date;
        List<TimesheetEntry> entries = timesheets.findByProjectAndTenant(projectId, user.getTenant().getId()).stream()
            .filter((entry) -> day.equals(entry.getWorkDate())).toList();
        Set<String> people = new LinkedHashSet<>();
        Set<String> notes = new LinkedHashSet<>();
        BigDecimal hours = BigDecimal.ZERO;
        for (TimesheetEntry entry : entries) {
            if (entry.getUser() != null) people.add(name(entry.getUser()));
            if (entry.getDescription() != null && !entry.getDescription().isBlank()) notes.add(entry.getDescription().trim());
            hours = hours.add(entry.getTotalHours() == null ? BigDecimal.ZERO : entry.getTotalHours());
        }
        List<String> used = materials.findByProjectAndTenant(projectId, user.getTenant().getId()).stream()
            .filter((line) -> line.getCreatedAt() != null && day.equals(line.getCreatedAt().toLocalDate()))
            .map((line) -> line.getMaterial().getName() + " × " + line.getQuantity().stripTrailingZeros().toPlainString())
            .toList();
        return new DiarySuggestion(day, String.join(", ", people), hours, String.join("\n", notes), String.join(", ", used));
    }

    // ---- sign-offs ---------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<SignoffView> signoffs(User user, Long projectId) {
        project(user, projectId);
        return signoffs.findByProjectIdOrderBySignedAtDesc(projectId).stream().map(JobHub::view).toList();
    }

    public record SignoffInput(String kind, String description, String signerName, String signatureData) {
    }

    @Transactional
    public SignoffView addSignoff(User user, Long projectId, SignoffInput input) {
        requireWriter(user);
        project(user, projectId);
        String kind = input.kind() == null ? "HANDOVER" : input.kind();
        if (!SIGNOFF_KINDS.contains(kind)) throw bad("Tuntematon kuittauksen laji.");
        String signature = input.signatureData();
        if (signature == null || !signature.startsWith("data:image/png;base64,")) throw bad("Allekirjoitus puuttuu.");
        if (signature.length() > 700_000) throw bad("Allekirjoitus on liian suuri.");
        JobRows.Signoff signoff = new JobRows.Signoff();
        signoff.setTenantId(user.getTenant().getId());
        signoff.setProjectId(projectId);
        signoff.setKind(kind);
        signoff.setDescription(optional(input.description(), 2000, "Kuvaus"));
        signoff.setSignerName(required(input.signerName(), 120, "Nimenselvennys"));
        signoff.setSignatureData(signature);
        signoff.setRecordedById(user.getId());
        signoff.setRecordedByName(name(user));
        signoffs.save(signoff);
        audit.record("job.signoff", "Project", projectId, kind + ": " + signoff.getSignerName());
        return view(signoff);
    }

    @Transactional
    public void deleteSignoff(User user, Long projectId, Long signoffId) {
        requireOffice(user);
        project(user, projectId);
        signoffs.findById(signoffId).filter((row) -> row.getProjectId().equals(projectId)).ifPresent((row) -> {
            signoffs.delete(row);
            audit.record("job.signoff_deleted", "Project", projectId, row.getKind() + ": " + row.getSignerName());
        });
    }

    // ---- complaints --------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ComplaintView> complaints(User user, Long projectId) {
        project(user, projectId);
        List<JobFileRepository.Info> all = files.listOf(projectId);
        return complaints.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
            .map((row) -> view(row, all.stream().filter((file) -> row.getId().equals(file.complaintId())).toList()))
            .toList();
    }

    public record ComplaintInput(String title, String description, String reporterName, String reporterContact) {
    }

    @Transactional
    public ComplaintView addComplaint(User user, Long projectId, ComplaintInput input) {
        requireWriter(user);
        project(user, projectId);
        JobRows.Complaint complaint = newComplaint(user.getTenant().getId(), projectId, input, "STAFF");
        complaint.setCreatedById(user.getId());
        complaints.save(complaint);
        audit.record("job.complaint", "Project", projectId, complaint.getTitle());
        return view(complaint, List.of());
    }

    public record ComplaintUpdate(String status, String resolution) {
    }

    @Transactional
    public ComplaintView updateComplaint(User user, Long projectId, Long complaintId, ComplaintUpdate update) {
        requireOffice(user);
        project(user, projectId);
        JobRows.Complaint complaint = complaints.findById(complaintId).filter((row) -> row.getProjectId().equals(projectId))
            .orElseThrow(() -> notFound("Reklamaatiota ei löydy."));
        if (update.status() != null) {
            if (!COMPLAINT_STATUSES.contains(update.status())) throw bad("Tuntematon tila.");
            boolean closing = update.status().equals("RESOLVED") || update.status().equals("REJECTED");
            if (closing && (update.resolution() == null || update.resolution().isBlank()) && complaint.getResolution() == null) {
                throw bad("Kirjoita, miten reklamaatio ratkaistiin.");
            }
            complaint.setStatus(update.status());
            complaint.setResolvedAt(closing ? Instant.now() : null);
        }
        if (update.resolution() != null) complaint.setResolution(optional(update.resolution(), 4000, "Ratkaisu"));
        audit.record("job.complaint_updated", "Project", projectId, complaint.getTitle() + ": " + complaint.getStatus());
        return view(complaint, files.listOf(projectId).stream().filter((file) -> complaint.getId().equals(file.complaintId())).toList());
    }

    /** Makes the customer's complaint link for a job (a new one replaces the old). Returns the token. */
    @Transactional
    public String newComplaintLink(User user, Long projectId) {
        requireOffice(user);
        Project project = project(user, projectId);
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        project.setComplaintTokenHash(hash(token));
        audit.record("job.complaint_link", "Project", projectId, null);
        return token;
    }

    /** For the public complaint page. Runs in system scope (see the portal controller). */
    @Transactional(readOnly = true)
    public Project projectForComplaintToken(String token) {
        return projects.findByComplaintTokenHash(hash(token == null ? "" : token))
            .filter((project) -> project.getTenant().isActive())
            .orElseThrow(() -> notFound("Linkki ei ole voimassa. Pyydä yritykseltä uusi linkki."));
    }

    @Transactional
    public JobRows.Complaint customerComplaint(String token, ComplaintInput input, List<UploadedFile> photos) {
        Project project = projectForComplaintToken(token);
        if (input.reporterName() == null || input.reporterName().isBlank()) throw bad("Kirjoita nimesi.");
        if (input.reporterContact() == null || input.reporterContact().isBlank()) throw bad("Kirjoita puhelinnumero tai sähköposti.");
        if (photos.size() > 5) throw bad("Voit liittää enintään viisi kuvaa.");
        JobRows.Complaint complaint = newComplaint(project.getTenant().getId(), project.getId(), input, "CUSTOMER");
        complaints.save(complaint);
        for (UploadedFile photo : photos) {
            if (!photo.contentType().startsWith("image/")) throw bad("Liitä vain kuvia.");
            storeFile(project.getTenant().getId(), project.getId(), complaint.getId(), "Reklamaatiot", photo, null, complaint.getReporterName());
        }
        audit.recordSystem(project.getTenant().getId(), "job.complaint_customer", "Project", project.getId(), complaint.getTitle());
        Long tenantId = project.getTenant().getId();
        push.notify(tenantId, push.office(tenantId), "Uusi reklamaatio", project.getName() + ": " + complaint.getTitle(),
            java.util.Map.of("type", "complaint", "jobId", String.valueOf(project.getId())));
        return complaint;
    }

    private JobRows.Complaint newComplaint(Long tenantId, Long projectId, ComplaintInput input, String source) {
        JobRows.Complaint complaint = new JobRows.Complaint();
        complaint.setTenantId(tenantId);
        complaint.setProjectId(projectId);
        complaint.setTitle(required(input.title(), 200, "Otsikko"));
        complaint.setDescription(optional(input.description(), 4000, "Kuvaus"));
        complaint.setReporterName(optional(input.reporterName(), 120, "Nimi"));
        complaint.setReporterContact(optional(input.reporterContact(), 320, "Yhteystieto"));
        complaint.setSource(source);
        complaint.setStatus("OPEN");
        return complaint;
    }

    // ---- costs -------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<CostView> costs(User user, Long projectId) {
        requireOfficeData(user);
        project(user, projectId);
        return costs.findByProjectIdOrderByCostDateDescIdDesc(projectId).stream().map(JobHub::view).toList();
    }

    public record CostInput(LocalDate date, String costType, String description, BigDecimal amount) {
    }

    @Transactional
    public CostView addCost(User user, Long projectId, CostInput input) {
        requireOffice(user);
        project(user, projectId);
        String type = input.costType() == null ? "OTHER" : input.costType();
        if (!COST_TYPES.contains(type)) throw bad("Tuntematon kustannuslaji.");
        if (input.amount() == null || input.amount().signum() <= 0) throw bad("Summan on oltava yli 0 €.");
        if (input.amount().compareTo(new BigDecimal("10000000")) > 0) throw bad("Tarkista summa.");
        JobRows.Cost cost = new JobRows.Cost();
        cost.setTenantId(user.getTenant().getId());
        cost.setProjectId(projectId);
        cost.setCostDate(input.date() == null ? LocalDate.now() : input.date());
        cost.setCostType(type);
        cost.setDescription(required(input.description(), 300, "Kuvaus"));
        cost.setAmount(input.amount().setScale(2, RoundingMode.HALF_UP));
        cost.setCreatedById(user.getId());
        costs.save(cost);
        audit.record("job.cost", "Project", projectId, cost.getDescription() + " " + cost.getAmount() + " €");
        return view(cost);
    }

    @Transactional
    public void deleteCost(User user, Long projectId, Long costId) {
        requireOffice(user);
        project(user, projectId);
        costs.findById(costId).filter((row) -> row.getProjectId().equals(projectId)).ifPresent((row) -> {
            costs.delete(row);
            audit.record("job.cost_deleted", "Project", projectId, row.getDescription() + " " + row.getAmount() + " €");
        });
    }

    // ---- files -------------------------------------------------------------------------------

    public record UploadedFile(String fileName, String contentType, byte[] data) {
    }

    @Transactional(readOnly = true)
    public List<JobFileRepository.Info> files(User user, Long projectId) {
        project(user, projectId);
        return files.listOf(projectId);
    }

    @Transactional
    public JobFileRepository.Info upload(User user, Long projectId, String folder, UploadedFile file) {
        requireWriter(user);
        project(user, projectId);
        JobRows.File stored = storeFile(user.getTenant().getId(), projectId, null, folder, file, user.getId(), name(user));
        return new JobFileRepository.Info(stored.getId(), projectId, null, stored.getFolder(), stored.getFileName(), stored.getContentType(),
            stored.getSizeBytes(), stored.getUploadedByName(), stored.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public JobRows.File download(User user, Long projectId, Long fileId) {
        project(user, projectId);
        return files.findById(fileId).filter((row) -> row.getProjectId().equals(projectId)).orElseThrow(() -> notFound("Tiedostoa ei löydy."));
    }

    @Transactional
    public void deleteFile(User user, Long projectId, Long fileId) {
        requireWriter(user);
        project(user, projectId);
        files.findById(fileId).filter((row) -> row.getProjectId().equals(projectId)).ifPresent((row) -> {
            if (!Objects.equals(row.getUploadedById(), user.getId())) requireOffice(user);
            files.delete(row);
        });
    }

    private JobRows.File storeFile(Long tenantId, Long projectId, Long complaintId, String folder, UploadedFile file, Long userId, String userName) {
        if (file.data() == null || file.data().length == 0) throw bad("Tiedosto on tyhjä.");
        if (file.data().length > MAX_FILE_BYTES) throw bad("Tiedosto on liian suuri (enintään 15 Mt).");
        if (files.totalBytes(tenantId) + file.data().length > companyQuotaBytes) {
            throw bad("Yrityksen tiedostotila on täynnä. Poista vanhoja tiedostoja tai ota yhteyttä tukeen.");
        }
        String type = FileTypes.detect(file.fileName(), file.data());
        if (type == null) throw bad("Tätä tiedostotyyppiä ei voi tallentaa. Sallittuja ovat kuvat, PDF, Office-tiedostot ja teksti.");
        JobRows.File row = new JobRows.File();
        row.setTenantId(tenantId);
        row.setProjectId(projectId);
        row.setComplaintId(complaintId);
        row.setFolder(folder == null || folder.isBlank() ? "Yleiset" : required(folder, 60, "Kansio"));
        row.setFileName(FileTypes.safeName(file.fileName()));
        row.setContentType(type);
        row.setSizeBytes(file.data().length);
        row.setData(file.data());
        row.setUploadedById(userId);
        row.setUploadedByName(userName);
        return files.save(row);
    }

    // ---- billing status and profitability ---------------------------------------------------

    /**
     * Jobs with something to invoice (Laskutettava): hours or materials not yet invoiced on an hourly job,
     * or approved extra work or billable supplier costs not yet invoiced on any job.
     */
    @Transactional(readOnly = true)
    public java.util.Set<Long> toInvoice(User user) {
        requireOfficeData(user);
        Long tenantId = user.getTenant().getId();
        java.util.Set<Long> hourlyOnly = new java.util.HashSet<>(timesheets.findProjectIdsWithUnbilled(tenantId));
        hourlyOnly.addAll(materials.findProjectIdsWithUnbilled(tenantId));
        java.util.Set<Long> out = new java.util.TreeSet<>();
        for (Project p : projects.findByTenantId(tenantId)) {
            if (p.getBillingMode() != BillingMode.FIXED_PRICE && hourlyOnly.contains(p.getId())) out.add(p.getId());
        }
        out.addAll(extraWorks.findProjectIdsWithUnbilled(tenantId));
        out.addAll(purchases.findProjectIdsWithUnbilled(tenantId));
        return out;
    }

    @Transactional(readOnly = true)
    public BillingStatus billingStatus(User user, Long projectId) {
        requireOfficeData(user);
        Project project = project(user, projectId);
        Long tenantId = user.getTenant().getId();
        List<BillingPart> parts = new ArrayList<>();
        if (project.getBillingMode() == BillingMode.FIXED_PRICE) {
            BigDecimal total = BigDecimal.ZERO;
            BigDecimal billed = BigDecimal.ZERO;
            for (ProjectInstalment instalment : instalments.findByProject(projectId, tenantId)) {
                total = total.add(instalment.getAmount());
                if (instalment.getInvoice() != null) billed = billed.add(instalment.getAmount());
            }
            parts.add(part("INSTALMENTS", "Maksuerät", total, billed));
        } else {
            BigDecimal hoursTotal = BigDecimal.ZERO;
            BigDecimal hoursBilled = BigDecimal.ZERO;
            for (TimesheetEntry entry : timesheets.findByProjectAndTenant(projectId, tenantId)) {
                BigDecimal value = salesValue(entry);
                hoursTotal = hoursTotal.add(value);
                if (entry.getInvoice() != null || entry.isBilledOutside()) hoursBilled = hoursBilled.add(value);
            }
            parts.add(part("HOURS", "Työt", hoursTotal, hoursBilled));
            BigDecimal materialTotal = BigDecimal.ZERO;
            BigDecimal materialBilled = BigDecimal.ZERO;
            for (JobMaterial line : materials.findByProjectAndTenant(projectId, tenantId)) {
                BigDecimal value = salesValue(line);
                materialTotal = materialTotal.add(value);
                if (line.getInvoice() != null || line.isBilledOutside()) materialBilled = materialBilled.add(value);
            }
            parts.add(part("MATERIALS", "Materiaalit", materialTotal, materialBilled));
        }
        BigDecimal purchaseTotal = BigDecimal.ZERO;
        BigDecimal purchaseBilled = BigDecimal.ZERO;
        for (PurchaseAllocation allocation : purchases.findByProject(projectId, tenantId)) {
            if (!allocation.isBillable()) continue;
            BigDecimal value = salesValue(allocation);
            purchaseTotal = purchaseTotal.add(value);
            if (allocation.getInvoice() != null || allocation.isBilledOutside()) purchaseBilled = purchaseBilled.add(value);
        }
        parts.add(part("PURCHASES", "Ostolaskut", purchaseTotal, purchaseBilled));
        BigDecimal extraTotal = BigDecimal.ZERO;
        BigDecimal extraBilled = BigDecimal.ZERO;
        for (ExtraWork work : extraWorks.findByProject(projectId, tenantId)) {
            if (work.getStatus() != ExtraWorkStatus.APPROVED || work.getAmount() == null) continue;
            extraTotal = extraTotal.add(work.getAmount());
            if (work.getInvoice() != null) extraBilled = extraBilled.add(work.getAmount());
        }
        parts.add(part("EXTRA_WORK", "Lisätyöt", extraTotal, extraBilled));

        BigDecimal total = parts.stream().map(BillingPart::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal billed = parts.stream().map(BillingPart::billed).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unbilled = money(total.subtract(billed));
        String state = total.signum() == 0 ? "NOTHING" : unbilled.signum() > 0 ? "TO_BILL" : "BILLED";
        LocalDate last = projectInvoices(tenantId, projectId).stream().map(Invoice::getIssueDate).filter(Objects::nonNull)
            .max(Comparator.naturalOrder()).orElse(null);
        return new BillingStatus(state, project.getBillingMode().name(), last, unbilled, percent(billed, total), parts);
    }

    /**
     * "Merkitse laskutetuksi": hours, materials and re-billed purchases billed some other way are marked
     * so they are never put on an invoice here. Returns how many rows were marked.
     */
    @Transactional
    public int markBilled(User user, Long projectId) {
        requireOffice(user);
        Project project = project(user, projectId);
        Long tenantId = user.getTenant().getId();
        int marked = 0;
        if (project.getBillingMode() != BillingMode.FIXED_PRICE) {
            for (TimesheetEntry entry : timesheets.findByProjectAndTenant(projectId, tenantId)) {
                if (entry.getInvoice() == null && !entry.isBilledOutside()) { entry.setBilledOutside(true); marked++; }
            }
            for (JobMaterial line : materials.findByProjectAndTenant(projectId, tenantId)) {
                if (line.getInvoice() == null && !line.isBilledOutside()) { line.setBilledOutside(true); marked++; }
            }
        }
        for (PurchaseAllocation allocation : purchases.findByProject(projectId, tenantId)) {
            if (allocation.isBillable() && allocation.getInvoice() == null && !allocation.isBilledOutside()) { allocation.setBilledOutside(true); marked++; }
        }
        audit.record("job.marked_billed", "Project", projectId, marked + " riviä");
        return marked;
    }

    @Transactional(readOnly = true)
    public Economy economy(User user, Long projectId, boolean includeSubJobs) {
        requireOfficeData(user);
        Project project = project(user, projectId);
        Long tenantId = user.getTenant().getId();
        List<Project> scope = new ArrayList<>();
        scope.add(project);
        List<Project> subJobs = children(user, projectId);
        if (includeSubJobs) scope.addAll(subJobs);

        BigDecimal value = BigDecimal.ZERO;
        BigDecimal labour = BigDecimal.ZERO;
        BigDecimal material = BigDecimal.ZERO;
        BigDecimal bought = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        BigDecimal invoiced = BigDecimal.ZERO;
        Map<Long, BigDecimal> personCosts = workforce.hourlyCosts(tenantId);
        for (Project job : scope) {
            boolean fixed = job.getBillingMode() == BillingMode.FIXED_PRICE;
            if (fixed) {
                // A fixed price is the contract value (Arvo) when one is set, else the payment schedule.
                if (job.getContractValue() != null) value = value.add(job.getContractValue());
                else for (ProjectInstalment instalment : instalments.findByProject(job.getId(), tenantId)) value = value.add(instalment.getAmount());
            }
            for (TimesheetEntry entry : timesheets.findByProjectAndTenant(job.getId(), tenantId)) {
                BigDecimal hours = entry.getTotalHours() == null ? BigDecimal.ZERO : entry.getTotalHours();
                labour = labour.add(hours.multiply(costRate(entry, personCosts)));
                if (!fixed) value = value.add(salesValue(entry));
            }
            for (JobMaterial line : materials.findByProjectAndTenant(job.getId(), tenantId)) {
                BigDecimal unitCost = line.getUnitCost() != null ? line.getUnitCost()
                    : line.getMaterial().getPurchasePrice() == null ? BigDecimal.ZERO : line.getMaterial().getPurchasePrice();
                material = material.add(orZero(line.getQuantity()).multiply(unitCost));
                if (!fixed) value = value.add(salesValue(line));
            }
            for (PurchaseAllocation allocation : purchases.findByProject(job.getId(), tenantId)) {
                bought = bought.add(allocation.getAmount());
                if (allocation.isBillable()) value = value.add(salesValue(allocation));
            }
            for (ExtraWork work : extraWorks.findByProject(job.getId(), tenantId)) {
                if (work.getStatus() == ExtraWorkStatus.APPROVED && work.getAmount() != null) value = value.add(work.getAmount());
            }
            for (JobRows.Cost cost : costs.findByProjectIdOrderByCostDateDescIdDesc(job.getId())) {
                switch (cost.getCostType()) {
                    case "LABOUR" -> labour = labour.add(cost.getAmount());
                    case "MATERIAL" -> material = material.add(cost.getAmount());
                    default -> other = other.add(cost.getAmount());
                }
            }
            for (Invoice invoice : projectInvoices(tenantId, job.getId())) {
                if (invoice.getStatus() != InvoiceStatus.DRAFT && invoice.getSubtotal() != null) invoiced = invoiced.add(invoice.getSubtotal());
            }
        }
        BigDecimal totalCost = labour.add(material).add(bought).add(other);
        List<CostPart> parts = List.of(
            new CostPart("LABOUR", "Työtunnit", money(labour), percent(labour, totalCost)),
            new CostPart("MATERIAL", "Materiaalit", money(material), percent(material, totalCost)),
            new CostPart("PURCHASES", "Ostolaskut", money(bought), percent(bought, totalCost)),
            new CostPart("OTHER", "Muut kulut", money(other), percent(other, totalCost)));
        BigDecimal margin = value.subtract(totalCost);
        return new Economy(money(value), money(invoiced), money(totalCost), money(margin), percent(margin, value), parts,
            includeSubJobs, subJobs.size());
    }

    @Transactional(readOnly = true)
    public Summary summary(User user, Long projectId) {
        project(user, projectId);
        boolean money = user.getRole().seesOfficeData();
        List<Task> jobTasks = tasks.findByProjectAndTenant(projectId, user.getTenant().getId());
        BillingStatus billing = money ? billingStatus(user, projectId) : null;
        Economy economy = money ? economy(user, projectId, false) : null;
        int[] formCounts = jobForms.counts(projectId);
        return new Summary(
            contacts.findByProjectIdOrderByPositionAscIdAsc(projectId).size(),
            children(user, projectId).size(),
            (int) files.countIn(List.of(projectId)),
            diary.findByProjectIdOrderByEntryDateDesc(projectId).size(),
            signoffs.findByProjectIdOrderBySignedAtDesc(projectId).size(),
            (int) complaints.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
                .filter((row) -> row.getStatus().equals("OPEN") || row.getStatus().equals("IN_PROGRESS")).count(),
            (int) jobTasks.stream().filter((task) -> task.getStatus() == TaskStatus.COMPLETED).count(),
            jobTasks.size(),
            billing == null ? null : billing.unbilled(),
            economy == null || economy.value().signum() == 0 ? null : economy.marginPercent(),
            billing == null ? null : billing.state(),
            formCounts[0], formCounts[1], money ? openOrders.applyAsInt(projectId) : 0);
    }

    // ---- helpers -----------------------------------------------------------------------------

    private interface FormCounts {
        int[] counts(Long projectId);
    }

    private List<Invoice> projectInvoices(Long tenantId, Long projectId) {
        return invoices.findByTenantId(tenantId).stream()
            .filter((invoice) -> invoice.getProject() != null && projectId.equals(invoice.getProject().getId())).toList();
    }

    private List<Project> children(User user, Long projectId) {
        return projects.findByTenantId(user.getTenant().getId()).stream()
            .filter((project) -> project.getParent() != null && projectId.equals(project.getParent().getId()))
            .sorted(Comparator.comparing(Project::getId)).toList();
    }

    private static BigDecimal salesValue(TimesheetEntry entry) {
        BigDecimal rate = entry.getWorkType() == null || entry.getWorkType().getHourlyRate() == null ? BigDecimal.ZERO : entry.getWorkType().getHourlyRate();
        return orZero(entry.getTotalHours()).multiply(rate);
    }

    private static BigDecimal salesValue(JobMaterial line) {
        return orZero(line.getQuantity()).multiply(orZero(line.getUnitPrice()));
    }

    private static BigDecimal salesValue(PurchaseAllocation allocation) {
        BigDecimal markup = orZero(allocation.getMarkupPercent());
        return allocation.getAmount().multiply(BigDecimal.ONE.add(markup.movePointLeft(2)));
    }

    private static BillingPart part(String key, String label, BigDecimal total, BigDecimal billed) {
        return new BillingPart(key, label, money(total), money(billed), percent(billed, total));
    }

    /** The job for an AI feature, with the same access check as the hub's own views. */
    public Project projectForAi(User user, Long projectId) {
        return project(user, projectId);
    }

    public void requireOfficeForAi(User user) {
        requireOfficeData(user);
    }

    Project project(User user, Long projectId) {
        return projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> notFound("Työtä ei löydy."));
    }

    private static void requireWriter(User user) {
        if (user.getRole() == Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sinulla on lukuoikeus, joten et voi muuttaa tietoja.");
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tämä on toimiston tehtävä.");
    }

    private static void requireOfficeData(User user) {
        if (!user.getRole().seesOfficeData()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Talouden tiedot näkyvät vain toimistolle.");
    }

    private static String name(User user) {
        return (user.getFirstName() + " " + user.getLastName()).trim();
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Integer percent(BigDecimal part, BigDecimal whole) {
        if (whole == null || whole.signum() == 0) return null;
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 0, RoundingMode.HALF_UP).intValue();
    }

    private static String required(String value, int max, String field) {
        if (value == null || value.isBlank()) throw bad(field + " puuttuu.");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw bad(field + " on liian pitkä (enintään " + max + " merkkiä).");
        return trimmed;
    }

    private static String optional(String value, int max, String field) {
        return value == null || value.isBlank() ? null : required(value, max, field);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static ContactView view(JobRows.Contact row) {
        return new ContactView(row.getId(), row.getName(), row.getRole(), row.getPhone(), row.getEmail());
    }

    private static DiaryView view(JobRows.DiaryEntry row) {
        return new DiaryView(row.getId(), row.getEntryDate(), row.getWeather(), row.getWorkers(), row.getWorkDone(), row.getDeviations(),
            row.getAuthorName(), row.getUpdatedAt());
    }

    private static SignoffView view(JobRows.Signoff row) {
        return new SignoffView(row.getId(), row.getKind(), row.getDescription(), row.getSignerName(), row.getSignatureData(), row.getSignedAt(),
            row.getRecordedByName());
    }

    private static ComplaintView view(JobRows.Complaint row, List<JobFileRepository.Info> attached) {
        return new ComplaintView(row.getId(), row.getTitle(), row.getDescription(), row.getStatus(), row.getSource(), row.getReporterName(),
            row.getReporterContact(), row.getResolution(), row.getCreatedAt(), row.getResolvedAt(), attached);
    }

    private static CostView view(JobRows.Cost row) {
        return new CostView(row.getId(), row.getCostDate(), row.getCostType(), row.getDescription(), row.getAmount());
    }

    /** A person's hourly cost with overheads when set (Palkat), otherwise the work type's cost rate. */
    public static BigDecimal costRate(TimesheetEntry entry, Map<Long, BigDecimal> personCosts) {
        BigDecimal own = entry.getUser() == null ? null : personCosts.get(entry.getUser().getId());
        if (own != null) return own;
        return entry.getWorkType() == null || entry.getWorkType().getCostRate() == null ? BigDecimal.ZERO : entry.getWorkType().getCostRate();
    }
}
