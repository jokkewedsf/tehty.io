package com.erp.backend.jobs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.tenancy.TenantAddresses;

/** The job hub's API under /api/projects/{id}/..., and the customer's complaint page under /api/portal. Rules are in JobHub. */
@RestController
public class JobHubController {

    private static final String JOB = "/api/projects/{projectId}";

    private final JobHub hub;
    private final CurrentTenant currentTenant;
    private final TenantAddresses addresses;

    public JobHubController(JobHub hub, CurrentTenant currentTenant, TenantAddresses addresses) {
        this.hub = hub;
        this.currentTenant = currentTenant;
        this.addresses = addresses;
    }

    public record Name(String name) {
    }

    @GetMapping(JOB + "/hub")
    public JobHub.Summary summary(@PathVariable Long projectId) {
        return hub.summary(user(), projectId);
    }

    @GetMapping(JOB + "/contacts")
    public List<JobHub.ContactView> contacts(@PathVariable Long projectId) {
        return hub.contacts(user(), projectId);
    }

    @PostMapping(JOB + "/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    public JobHub.ContactView addContact(@PathVariable Long projectId, @RequestBody JobHub.ContactInput input) {
        return hub.saveContact(user(), projectId, null, input);
    }

    @PutMapping(JOB + "/contacts/{contactId}")
    public JobHub.ContactView updateContact(@PathVariable Long projectId, @PathVariable Long contactId, @RequestBody JobHub.ContactInput input) {
        return hub.saveContact(user(), projectId, contactId, input);
    }

    @DeleteMapping(JOB + "/contacts/{contactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteContact(@PathVariable Long projectId, @PathVariable Long contactId) {
        hub.deleteContact(user(), projectId, contactId);
    }

    @GetMapping(JOB + "/sub-jobs")
    public List<JobHub.SubJobView> subJobs(@PathVariable Long projectId) {
        return hub.subJobs(user(), projectId);
    }

    @PostMapping(JOB + "/sub-jobs")
    @ResponseStatus(HttpStatus.CREATED)
    public JobHub.SubJobView addSubJob(@PathVariable Long projectId, @RequestBody Name request) {
        return hub.addSubJob(user(), projectId, request.name());
    }

    @GetMapping(JOB + "/diary")
    public List<JobHub.DiaryView> diary(@PathVariable Long projectId) {
        return hub.diary(user(), projectId);
    }

    @GetMapping(JOB + "/diary/suggestion")
    public JobHub.DiarySuggestion diarySuggestion(@PathVariable Long projectId, @RequestParam(required = false) LocalDate date) {
        return hub.suggestDiary(user(), projectId, date);
    }

    @PostMapping(JOB + "/diary")
    public JobHub.DiaryView saveDiary(@PathVariable Long projectId, @RequestBody JobHub.DiaryInput input) {
        return hub.saveDiary(user(), projectId, input);
    }

    @DeleteMapping(JOB + "/diary/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDiary(@PathVariable Long projectId, @PathVariable Long entryId) {
        hub.deleteDiary(user(), projectId, entryId);
    }

    @GetMapping(JOB + "/signoffs")
    public List<JobHub.SignoffView> signoffs(@PathVariable Long projectId) {
        return hub.signoffs(user(), projectId);
    }

    @PostMapping(JOB + "/signoffs")
    @ResponseStatus(HttpStatus.CREATED)
    public JobHub.SignoffView addSignoff(@PathVariable Long projectId, @RequestBody JobHub.SignoffInput input) {
        return hub.addSignoff(user(), projectId, input);
    }

    @DeleteMapping(JOB + "/signoffs/{signoffId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSignoff(@PathVariable Long projectId, @PathVariable Long signoffId) {
        hub.deleteSignoff(user(), projectId, signoffId);
    }

    @GetMapping(JOB + "/complaints")
    public List<JobHub.ComplaintView> complaints(@PathVariable Long projectId) {
        return hub.complaints(user(), projectId);
    }

    @PostMapping(JOB + "/complaints")
    @ResponseStatus(HttpStatus.CREATED)
    public JobHub.ComplaintView addComplaint(@PathVariable Long projectId, @RequestBody JobHub.ComplaintInput input) {
        return hub.addComplaint(user(), projectId, input);
    }

    @PutMapping(JOB + "/complaints/{complaintId}")
    public JobHub.ComplaintView updateComplaint(@PathVariable Long projectId, @PathVariable Long complaintId, @RequestBody JobHub.ComplaintUpdate update) {
        return hub.updateComplaint(user(), projectId, complaintId, update);
    }

    @PostMapping(JOB + "/complaint-link")
    public Map<String, String> complaintLink(@PathVariable Long projectId) {
        User user = user();
        String token = hub.newComplaintLink(user, projectId);
        return Map.of("url", addresses.linkBase(user.getTenant()) + "/reklamaatio/?t=" + token);
    }

    @GetMapping(JOB + "/costs")
    public List<JobHub.CostView> costs(@PathVariable Long projectId) {
        return hub.costs(user(), projectId);
    }

    @PostMapping(JOB + "/costs")
    @ResponseStatus(HttpStatus.CREATED)
    public JobHub.CostView addCost(@PathVariable Long projectId, @RequestBody JobHub.CostInput input) {
        return hub.addCost(user(), projectId, input);
    }

    @DeleteMapping(JOB + "/costs/{costId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCost(@PathVariable Long projectId, @PathVariable Long costId) {
        hub.deleteCost(user(), projectId, costId);
    }

    @GetMapping(JOB + "/files")
    public List<JobFileRepository.Info> files(@PathVariable Long projectId) {
        return hub.files(user(), projectId);
    }

    @PostMapping(value = JOB + "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public JobFileRepository.Info upload(@PathVariable Long projectId, @RequestParam("file") MultipartFile file,
                                         @RequestParam(value = "folder", required = false) String folder) {
        return hub.upload(user(), projectId, folder, read(file));
    }

    @GetMapping(JOB + "/files/{fileId}")
    public ResponseEntity<byte[]> download(@PathVariable Long projectId, @PathVariable Long fileId) {
        JobRows.File file = hub.download(user(), projectId, fileId);
        ContentDisposition disposition = (FileTypes.inline(file.getContentType()) ? ContentDisposition.inline() : ContentDisposition.attachment())
            .filename(file.getFileName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.getContentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header("X-Content-Type-Options", "nosniff")
            .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
            .body(file.getData());
    }

    @DeleteMapping(JOB + "/files/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFile(@PathVariable Long projectId, @PathVariable Long fileId) {
        hub.deleteFile(user(), projectId, fileId);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private JobReports reports;

    @GetMapping(JOB + "/report")
    public JobReports.Report report(@PathVariable Long projectId,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false) Long userId,
                                    @org.springframework.web.bind.annotation.RequestParam(required = false) java.util.List<Long> workTypeIds,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int rounding,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean subJobs,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "hours,materials") java.util.Set<String> include,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean costPrices,
                                    @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean salePrices) {
        return reports.report(user(), projectId, new JobReports.Options(from, to, userId, workTypeIds, rounding, subJobs,
            include.contains("hours"), include.contains("materials"), include.contains("expenses"), include.contains("purchases"), costPrices, salePrices));
    }

    @GetMapping("/api/projects/to-invoice")
    public java.util.Set<Long> toInvoice() {
        return hub.toInvoice(user());
    }

    @GetMapping(JOB + "/billing-status")
    public JobHub.BillingStatus billingStatus(@PathVariable Long projectId) {
        return hub.billingStatus(user(), projectId);
    }

    @PostMapping(JOB + "/mark-billed")
    public Map<String, Integer> markBilled(@PathVariable Long projectId) {
        return Map.of("marked", hub.markBilled(user(), projectId));
    }

    @GetMapping(JOB + "/economy")
    public JobHub.Economy economy(@PathVariable Long projectId, @RequestParam(defaultValue = "false") boolean includeSubJobs) {
        return hub.economy(user(), projectId, includeSubJobs);
    }

    // ---- the customer's complaint page (public; the link token is the permission) -----------

    public record ComplaintPage(String company, String jobName, String siteAddress) {
    }

    @GetMapping("/api/portal/complaints/{token}")
    public ComplaintPage complaintPage(@PathVariable String token) {
        Project project = hub.projectForComplaintToken(token);
        return new ComplaintPage(project.getTenant().getName(), project.getName(), project.getSiteAddress());
    }

    @PostMapping(value = "/api/portal/complaints/{token}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> sendComplaint(@PathVariable String token, @RequestParam String title,
                                             @RequestParam(required = false) String description, @RequestParam String name,
                                             @RequestParam String contact,
                                             @RequestParam(value = "photos", required = false) List<MultipartFile> photos) {
        List<JobHub.UploadedFile> uploads = new ArrayList<>();
        if (photos != null) for (MultipartFile photo : photos) if (!photo.isEmpty()) uploads.add(read(photo));
        JobRows.Complaint complaint = hub.customerComplaint(token, new JobHub.ComplaintInput(title, description, name, contact), uploads);
        return Map.of("id", complaint.getId(), "message", "Kiitos. Reklamaatio on vastaanotettu, ja yritys ottaa sinuun yhteyttä.");
    }

    private static JobHub.UploadedFile read(MultipartFile file) {
        try {
            String type = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
            return new JobHub.UploadedFile(file.getOriginalFilename(), type, file.getBytes());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedostoa ei voitu lukea.");
        }
    }

    private User user() {
        return currentTenant.requireUser();
    }
}
