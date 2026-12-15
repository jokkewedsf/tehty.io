package com.erp.backend.ai;

import static com.erp.backend.ai.AiService.map;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Project;
import com.erp.backend.entities.User;
import com.erp.backend.entities.WorkType;
import com.erp.backend.forms.Forms;
import com.erp.backend.jobs.JobHub;
import com.erp.backend.jobs.JobRows;
import com.erp.backend.orders.OrderRows;
import com.erp.backend.orders.PurchaseOrderLineRepository;
import com.erp.backend.orders.PurchaseOrderRepository;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ExtraWorkRepository;
import com.erp.backend.repositories.JobMaterialRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.ProjectInstalmentRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.repositories.TaskRepository;
import com.erp.backend.repositories.TimesheetEntryRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Builds what each AI feature sends: the requesting user's own company's data only, loaded through
 * the normal access checks, without customers' e-mail addresses or phone numbers. After the call,
 * {@code links} ties names in the draft back to records (customer, materials, order, job) so the
 * app can fill its forms; the draft itself is shown as the model wrote it.
 */
@Service
public class AiFeatures {

    private static final int MAX_ATTACHMENTS = 6;
    private static final long MAX_ATTACHMENT_BYTES = 5L * 1024 * 1024;

    /** What to send, files found on the server (complaint photos), and how to link the draft. */
    public record Prepared(Object data, List<AiProvider.Attachment> attachments, Function<JsonNode, Map<String, Object>> linker) {
    }

    private final JobHub hub;
    private final Forms forms;
    private final ProjectRepository projects;
    private final CustomerRepository customers;
    private final MaterialRepository materials;
    private final WorkTypeRepository workTypes;
    private final TaskRepository tasks;
    private final TimesheetEntryRepository hours;
    private final JobMaterialRepository jobMaterials;
    private final ExtraWorkRepository extraWorks;
    private final ProjectInstalmentRepository instalments;
    private final PurchaseOrderRepository orders;
    private final PurchaseOrderLineRepository orderLines;
    private final TransactionTemplate readOnly;

    public AiFeatures(JobHub hub, Forms forms, ProjectRepository projects, CustomerRepository customers, MaterialRepository materials,
                      WorkTypeRepository workTypes, TaskRepository tasks, TimesheetEntryRepository hours, JobMaterialRepository jobMaterials,
                      ExtraWorkRepository extraWorks, ProjectInstalmentRepository instalments, PurchaseOrderRepository orders,
                      PurchaseOrderLineRepository orderLines, PlatformTransactionManager transactions) {
        this.hub = hub;
        this.forms = forms;
        this.projects = projects;
        this.customers = customers;
        this.materials = materials;
        this.workTypes = workTypes;
        this.tasks = tasks;
        this.hours = hours;
        this.jobMaterials = jobMaterials;
        this.extraWorks = extraWorks;
        this.instalments = instalments;
        this.orders = orders;
        this.orderLines = orderLines;
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
    }

    /** Checks the uploaded files: images or PDF, at most 6, at most 5 MB each. */
    public static void checkAttachments(List<AiProvider.Attachment> attachments) {
        if (attachments.size() > MAX_ATTACHMENTS) throw bad("Liitä enintään " + MAX_ATTACHMENTS + " tiedostoa.");
        for (AiProvider.Attachment a : attachments) {
            if (!List.of("image/jpeg", "image/png", "image/gif", "image/webp", "application/pdf").contains(a.mediaType())) {
                throw bad("Tekoäly lukee vain kuvia (JPEG, PNG, WebP, GIF) ja PDF-tiedostoja.");
            }
            if (a.data().length > MAX_ATTACHMENT_BYTES) throw bad("Tiedosto on liian suuri (enintään 5 Mt).");
        }
    }

    public Prepared prepare(User user, AiFeature feature, Long projectId, Map<String, Object> params) {
        Map<String, Object> p = params == null ? Map.of() : params;
        return readOnly.execute((status) -> switch (feature) {
            case JOB_REPORT -> jobReport(user, need(projectId), p);
            case FORM_FILL -> formFill(user, need(projectId), p);
            case CHECKLIST -> checklist(user, need(projectId));
            case WORK_DESCRIPTION -> workDescription(user, need(projectId), p);
            case QUOTE_FROM_REQUEST -> quoteFromRequest(user);
            case INVOICE_CHECK -> invoiceCheck(user, need(projectId));
            case JOB_INSIGHT -> jobInsight(user, need(projectId));
            case COMPLAINT_TRIAGE -> complaint(user, need(projectId), p);
            case SUPPLIER_INVOICE -> supplierInvoice(user);
            case DEMO_COMPANY, CUSTOMER_SETUP -> throw bad("Tämä tehdään ylläpidon kautta.");
            case IMPORT_MAPPING -> importMapping(user, p);
        });
    }

    private Prepared jobReport(User user, Long projectId, Map<String, Object> p) {
        Project job = hub.projectForAi(user, projectId);
        LocalDate date = p.get("date") == null ? LocalDate.now() : LocalDate.parse(String.valueOf(p.get("date")));
        JobHub.DiarySuggestion today = hub.suggestDiary(user, projectId, date);
        return new Prepared(map("job", job(job), "date", date, "loggedToday", today), List.of(), (d) -> Map.of());
    }

    private Prepared formFill(User user, Long projectId, Map<String, Object> p) {
        Long formId = Long.valueOf(String.valueOf(Objects.requireNonNull(p.get("formId"), "formId")));
        Forms.FormView form = forms.forms(user, projectId).stream().filter((f) -> f.id().equals(formId)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lomaketta ei löydy."));
        List<Forms.Field> fillable = form.fields().stream()
            .filter((f) -> !List.of("heading", "photo", "signature").contains(f.type())).toList();
        List<Map<String, Object>> fields = fillable.stream().map((f) -> map("key", f.key(), "type", f.type(), "label", f.label(),
            "unit", f.unit(), "options", f.options())).toList();
        Map<String, Forms.Field> byKey = new HashMap<>();
        fillable.forEach((f) -> byKey.put(f.key(), f));
        return new Prepared(map("form", form.name(), "fields", fields, "alreadyFilled", form.values(),
            "job", job(hub.projectForAi(user, projectId))), List.of(), (draft) -> {
                Map<String, Object> values = new LinkedHashMap<>();
                for (JsonNode v : draft.path("values")) {
                    Forms.Field field = byKey.get(v.path("key").asText());
                    if (field == null) continue;
                    Object typed = typed(field, v.path("value").asText(""));
                    if (typed != null) values.put(field.key(), typed);
                }
                return Map.of("values", values);
            });
    }

    private static Object typed(Forms.Field field, String raw) {
        String value = raw.strip();
        if (value.isEmpty()) return null;
        switch (field.type()) {
            case "number":
                try {
                    return new BigDecimal(value.replace(',', '.').replace(" ", ""));
                } catch (NumberFormatException e) {
                    return null;
                }
            case "yesno":
                return value.equalsIgnoreCase("yes") || value.equalsIgnoreCase("kyllä") ? Boolean.TRUE
                    : value.equalsIgnoreCase("no") || value.equalsIgnoreCase("ei") ? Boolean.FALSE : null;
            case "choice":
                return field.options() != null && field.options().contains(value) ? value : null;
            case "date":
                try {
                    return LocalDate.parse(value).toString();
                } catch (Exception e) {
                    return null;
                }
            default:
                return value;
        }
    }

    private Prepared checklist(User user, Long projectId) {
        Project job = hub.projectForAi(user, projectId);
        List<String> existing = tasks.findByProjectAndTenant(projectId, user.getTenant().getId()).stream().map((t) -> t.getTitle()).toList();
        return new Prepared(map("job", job(job), "industry", user.getTenant().getDemoIndustry(), "existingTasks", existing), List.of(), (d) -> Map.of());
    }

    private Prepared workDescription(User user, Long projectId, Map<String, Object> p) {
        String purpose = String.valueOf(p.getOrDefault("purpose", "INVOICE"));
        if (!List.of("QUOTE", "INVOICE", "REPORT").contains(purpose)) throw bad("Tuntematon käyttötarkoitus.");
        Project job = hub.projectForAi(user, projectId);
        return new Prepared(map("purpose", purpose, "job", job(job), "diary", diary(user, projectId, 15),
            "materials", materialsUsed(user, projectId), "extraWork", extraWork(user, projectId)), List.of(), (d) -> Map.of());
    }

    private Prepared quoteFromRequest(User user) {
        Long tenantId = user.getTenant().getId();
        List<Customer> customerList = customers.findByTenantId(tenantId).stream().sorted(Comparator.comparing(Customer::getName)).limit(300).toList();
        List<WorkType> types = workTypes.findByTenantId(tenantId);
        List<Material> catalogue = materials.findByTenantId(tenantId).stream().sorted(Comparator.comparing(Material::getName)).limit(400).toList();
        Map<String, Object> data = map(
            "customers", customerList.stream().map((c) -> map("name", c.getName(), "city", c.getCity())).toList(),
            "workTypes", types.stream().map((w) -> map("name", w.getName(), "hourlyRate", w.getHourlyRate())).toList(),
            "materials", catalogue.stream().map((m) -> map("name", m.getName(), "sku", m.getSku(), "price", m.getSalesPrice())).toList(),
            "industry", user.getTenant().getDemoIndustry());
        return new Prepared(data, List.of(), (draft) -> {
            Map<String, Object> links = new LinkedHashMap<>();
            String customer = draft.path("matchedCustomer").asText("");
            customerList.stream().filter((c) -> c.getName().equalsIgnoreCase(customer.strip())).findFirst()
                .ifPresent((c) -> links.put("customerId", c.getId()));
            String type = draft.path("workType").asText("");
            types.stream().filter((w) -> w.getName().equalsIgnoreCase(type.strip())).findFirst().ifPresent((w) -> links.put("workTypeId", w.getId()));
            List<Object> rows = new ArrayList<>();
            for (JsonNode row : draft.path("rows")) {
                String name = row.path("material").asText("").strip();
                Long id = catalogue.stream().filter((m) -> m.getName().equalsIgnoreCase(name)).map(Material::getId).findFirst().orElse(null);
                rows.add(map("materialId", id, "quantity", row.path("quantity").asDouble(0)));
            }
            links.put("rows", rows);
            return links;
        });
    }

    private Prepared invoiceCheck(User user, Long projectId) {
        hub.requireOfficeForAi(user);
        Long tenantId = user.getTenant().getId();
        Project job = hub.projectForAi(user, projectId);
        List<Map<String, Object>> unbilledHours = hours.findByProjectAndTenant(projectId, tenantId).stream()
            .filter((h) -> h.getInvoice() == null && !h.isBilledOutside())
            .map((h) -> map("date", h.getWorkDate(), "hours", h.getTotalHours(), "workType", h.getWorkType() == null ? null : h.getWorkType().getName(),
                "description", h.getDescription(), "status", h.getStatus())).toList();
        List<Map<String, Object>> unbilledMaterials = jobMaterials.findByProjectAndTenant(projectId, tenantId).stream()
            .filter((m) -> m.getInvoice() == null && !m.isBilledOutside())
            .map((m) -> map("material", m.getMaterial() == null ? null : m.getMaterial().getName(), "quantity", m.getQuantity(),
                "unitPrice", m.getUnitPrice(), "unitCost", m.getUnitCost())).toList();
        List<Map<String, Object>> plan = instalments.findByProject(projectId, tenantId).stream()
            .map((i) -> map("name", i.getName(), "amount", i.getAmount(), "plannedDate", i.getPlannedDate(), "invoiced", i.getInvoice() != null)).toList();
        return new Prepared(map("job", job(job), "today", LocalDate.now(), "billing", hub.billingStatus(user, projectId),
            "unbilledHours", unbilledHours, "unbilledMaterials", unbilledMaterials, "instalments", plan,
            "extraWork", extraWork(user, projectId), "costs", hub.costs(user, projectId), "diary", diary(user, projectId, 20)),
            List.of(), (d) -> Map.of());
    }

    private Prepared jobInsight(User user, Long projectId) {
        hub.requireOfficeForAi(user);
        Project job = hub.projectForAi(user, projectId);
        List<Map<String, Object>> openTasks = tasks.findByProjectAndTenant(projectId, user.getTenant().getId()).stream()
            .filter((t) -> t.getStatus() == null || !t.getStatus().name().equals("DONE"))
            .map((t) -> map("title", t.getTitle(), "dueDate", t.getDueDate(), "status", t.getStatus())).toList();
        return new Prepared(map("job", job(job), "today", LocalDate.now(), "summary", hub.summary(user, projectId),
            "economy", hub.economy(user, projectId, true), "billing", hub.billingStatus(user, projectId), "openTasks", openTasks,
            "complaints", hub.complaints(user, projectId).stream().map((c) -> map("title", c.title(), "status", c.status(), "createdAt", c.createdAt())).toList(),
            "forms", forms.forms(user, projectId).stream().map((f) -> map("name", f.name(), "status", f.status())).toList(),
            "diary", diary(user, projectId, 8)), List.of(), (d) -> Map.of());
    }

    private Prepared complaint(User user, Long projectId, Map<String, Object> p) {
        Long complaintId = Long.valueOf(String.valueOf(Objects.requireNonNull(p.get("complaintId"), "complaintId")));
        List<JobHub.ComplaintView> all = hub.complaints(user, projectId);
        JobHub.ComplaintView complaint = all.stream().filter((c) -> c.id().equals(complaintId)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reklamaatiota ei löydy."));
        Project job = hub.projectForAi(user, projectId);
        List<AiProvider.Attachment> photos = new ArrayList<>();
        if (complaint.files() != null) {
            for (var info : complaint.files()) {
                if (photos.size() >= 4 || info.contentType() == null || !info.contentType().startsWith("image/") || info.sizeBytes() > MAX_ATTACHMENT_BYTES) continue;
                if (!List.of("image/jpeg", "image/png", "image/webp", "image/gif").contains(info.contentType())) continue;
                JobRows.File file = hub.download(user, projectId, info.id());
                photos.add(new AiProvider.Attachment(info.contentType(), file.getData()));
            }
        }
        return new Prepared(map("complaint", map("title", complaint.title(), "description", complaint.description(), "source", complaint.source(),
                "receivedAt", complaint.createdAt(), "photos", photos.size()),
            "job", job(job), "diary", diary(user, projectId, 15), "materials", materialsUsed(user, projectId),
            "otherComplaints", all.stream().filter((c) -> !c.id().equals(complaintId)).map((c) -> map("title", c.title(), "status", c.status())).toList()),
            photos, (d) -> Map.of());
    }

    private Prepared supplierInvoice(User user) {
        hub.requireOfficeForAi(user);
        Long tenantId = user.getTenant().getId();
        List<OrderRows.Order> open = orders.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
            .filter((o) -> o.getPurchaseInvoiceId() == null && !List.of("DRAFT", "CANCELLED").contains(o.getStatus())).limit(60).toList();
        Map<Long, List<OrderRows.Line>> lines = new HashMap<>();
        if (!open.isEmpty()) orderLines.findByOrderIdIn(open.stream().map(OrderRows.Order::getId).toList())
            .forEach((l) -> lines.computeIfAbsent(l.getOrderId(), (k) -> new ArrayList<>()).add(l));
        List<Project> jobs = projects.findByTenantId(tenantId).stream()
            .filter((j) -> j.getStatus() == null || !j.getStatus().name().equals("CANCELLED")).toList();
        Map<String, Object> data = map(
            "openPurchaseOrders", open.stream().map((o) -> map("number", o.getNumber(), "supplier", o.getSupplierName(),
                "lines", lines.getOrDefault(o.getId(), List.of()).stream().map((l) -> map("description", l.getDescription(),
                    "quantity", l.getQuantity(), "unit", l.getUnit(), "unitPrice", l.getUnitPrice())).toList())).toList(),
            "jobs", jobs.stream().limit(300).map((j) -> map("code", j.getCode(), "name", j.getName(), "address", j.getSiteAddress())).toList());
        return new Prepared(data, List.of(), (draft) -> {
            Map<String, Object> links = new LinkedHashMap<>();
            String number = draft.path("purchaseOrderNumber").asText("").strip();
            OrderRows.Order order = open.stream().filter((o) -> !number.isEmpty() && o.getNumber().equalsIgnoreCase(number)).findFirst().orElse(null);
            String code = draft.path("projectCode").asText("").strip();
            Long projectId = order != null ? order.getProjectId()
                : jobs.stream().filter((j) -> !code.isEmpty() && code.equalsIgnoreCase(j.getCode())).map(Project::getId).findFirst().orElse(null);
            String businessId = draft.path("supplierBusinessId").asText("").strip();
            links.put("businessIdValid", businessId.isEmpty() || com.erp.backend.services.FinnishBusinessId.isValid(businessId));
            links.put("purchaseOrderId", order == null ? null : order.getId());
            links.put("projectId", projectId);
            if (order != null) links.put("orderDifferences", differences(lines.getOrDefault(order.getId(), List.of()), draft.path("lines")));
            return links;
        });
    }

    @SuppressWarnings("unchecked")
    private Prepared importMapping(User user, Map<String, Object> p) {
        hub.requireOfficeForAi(user);
        com.erp.backend.imports.ImportKind kind;
        try {
            kind = com.erp.backend.imports.ImportKind.parse(String.valueOf(p.get("kind")));
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage());
        }
        List<String> headers = p.get("headers") instanceof List<?> list ? list.stream().map(String::valueOf).limit(100).toList() : List.of();
        if (headers.isEmpty()) throw bad("Sarakkeet puuttuvat.");
        List<List<String>> sample = new ArrayList<>();
        if (p.get("sample") instanceof List<?> rows) {
            for (Object row : rows) {
                if (sample.size() >= 5 || !(row instanceof List<?> cells)) continue;
                sample.add(cells.stream().limit(100).map((cell) -> mask(String.valueOf(cell))).toList());
            }
        }
        List<Map<String, Object>> fields = kind.fields().stream().map((f) -> map("key", f.key(), "label", f.label(), "required", f.required())).toList();
        com.erp.backend.imports.ImportKind finalKind = kind;
        return new Prepared(map("importing", kind.label(), "fields", fields, "columns", headers, "sampleRows", sample), List.of(), (draft) -> {
            Map<String, Object> mapping = new LinkedHashMap<>();
            for (JsonNode m : draft.path("mapping")) {
                String field = m.path("field").asText("");
                int column = m.path("column").asInt(-1);
                if (finalKind.field(field) != null && column >= 0 && column < headers.size() && !mapping.containsValue(column)) mapping.putIfAbsent(field, column);
            }
            return Map.of("mapping", mapping);
        });
    }

    /** Sample values keep their shape but not their content: letters become x and digits 9 after the first two characters. */
    static String mask(String value) {
        String v = value.length() > 40 ? value.substring(0, 40) : value;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            out.append(i < 2 ? c : Character.isLetter(c) ? 'x' : Character.isDigit(c) ? '9' : c);
        }
        return out.toString();
    }

    /** Plain comparison of order rows and invoice rows by description; the model's own warnings come in addition. */
    static List<String> differences(List<OrderRows.Line> ordered, JsonNode invoiced) {
        List<String> notes = new ArrayList<>();
        BigDecimal orderTotal = BigDecimal.ZERO;
        for (OrderRows.Line line : ordered) {
            if (line.getUnitPrice() != null && line.getQuantity() != null) orderTotal = orderTotal.add(line.getUnitPrice().multiply(line.getQuantity()));
            String key = norm(line.getDescription());
            JsonNode match = null;
            for (JsonNode row : invoiced) if (norm(row.path("description").asText()).contains(key) || key.contains(norm(row.path("description").asText()))) { match = row; break; }
            if (match == null) {
                notes.add("Tilattu rivi puuttuu laskulta: " + line.getDescription());
            } else if (line.getQuantity() != null && match.path("quantity").asDouble(0) > 0
                && BigDecimal.valueOf(match.path("quantity").asDouble()).compareTo(line.getQuantity()) != 0) {
                notes.add("Määrä eroaa: " + line.getDescription() + " tilattu " + line.getQuantity().stripTrailingZeros().toPlainString()
                    + ", laskutettu " + BigDecimal.valueOf(match.path("quantity").asDouble()).stripTrailingZeros().toPlainString());
            }
        }
        double invoicedTotal = 0;
        for (JsonNode row : invoiced) invoicedTotal += row.path("total").asDouble(0);
        if (orderTotal.signum() > 0 && invoicedTotal > orderTotal.doubleValue() * 1.05) {
            notes.add(String.format(Locale.ROOT, "Laskun rivit (%.2f €) ylittävät tilauksen (%.2f €) yli 5 %%.", invoicedTotal, orderTotal.doubleValue()));
        }
        return notes;
    }

    private static String norm(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9åäö]+", " ").strip();
    }

    private Map<String, Object> job(Project job) {
        return map("code", job.getCode(), "name", job.getName(), "customer", job.getCustomer() == null ? job.getClientName() : job.getCustomer().getName(),
            "siteAddress", job.getSiteAddress(), "description", job.getDescription(), "status", job.getStatus(),
            "billingMode", job.getBillingMode(), "startDate", job.getStartDate(), "endDate", job.getEndDate(),
            "progressPercent", job.getProgressPercent(), "budget", job.getBudget(), "fieldNotes", job.getFieldNotes());
    }

    private List<Map<String, Object>> diary(User user, Long projectId, int limit) {
        return hub.diary(user, projectId).stream().limit(limit).map((d) -> map("date", d.date(), "workers", d.workers(),
            "workDone", d.workDone(), "deviations", d.deviations())).toList();
    }

    private List<Map<String, Object>> materialsUsed(User user, Long projectId) {
        return jobMaterials.findByProjectAndTenant(projectId, user.getTenant().getId()).stream()
            .map((m) -> map("material", m.getMaterial() == null ? null : m.getMaterial().getName(), "quantity", m.getQuantity())).toList();
    }

    private List<Map<String, Object>> extraWork(User user, Long projectId) {
        return extraWorks.findByProject(projectId, user.getTenant().getId()).stream().map((w) -> map("title", w.getTitle(),
            "description", w.getDescription(), "amount", w.getAmount(), "status", w.getStatus(), "invoiced", w.getInvoice() != null)).toList();
    }

    private static Long need(Long projectId) {
        if (projectId == null) throw bad("Valitse työ.");
        return projectId;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
