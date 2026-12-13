package com.erp.backend.forms;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.jobs.JobFileRepository;
import com.erp.backend.repositories.ProjectRepository;
import com.erp.backend.services.AuditService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Forms filled on jobs: pressure tests, moisture measurements, commissioning records, roof reports and
 * the company's own forms. Built-in templates come from {@code form-templates/*.json}; a company can
 * copy and change them or make its own. A form on a job keeps a copy of its fields, is saved as it is
 * filled (on site, field by field), and is marked done once its required fields are filled.
 */
@Service
public class Forms {

    public static final Set<String> FIELD_TYPES = Set.of("heading", "text", "textarea", "number", "yesno", "choice", "date", "photo", "signature");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_FIELDS = 60;

    public record Field(String key, String type, String label, boolean required, String unit, List<String> options, String help) {
    }

    public record TemplateView(String key, String name, String industry, String description, boolean builtIn, List<Field> fields) {
    }

    public record FormView(Long id, String templateKey, String name, String status, List<Field> fields, Map<String, Object> values,
                           String createdByName, String updatedByName, Instant completedAt, Instant updatedAt, List<String> missing) {
    }

    public record TemplateInput(String name, String description, List<Field> fields) {
    }

    private final Map<String, TemplateView> builtIn = new LinkedHashMap<>();
    private final FormTemplateRepository templates;
    private final JobFormRepository forms;
    private final ProjectRepository projects;
    private final JobFileRepository files;
    private final AuditService audit;

    public Forms(FormTemplateRepository templates, JobFormRepository forms, ProjectRepository projects, JobFileRepository files,
                 AuditService audit) throws IOException {
        this.templates = templates;
        this.forms = forms;
        this.projects = projects;
        this.files = files;
        this.audit = audit;
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath:form-templates/*.json");
        List<TemplateView> loaded = new ArrayList<>();
        for (Resource resource : resources) {
            try (InputStream in = resource.getInputStream()) {
                JsonNode node = JSON.readTree(in);
                List<Field> fields = JSON.convertValue(node.get("fields"), new TypeReference<List<Field>>() { });
                checkFields(fields);
                loaded.add(new TemplateView("builtin:" + node.get("key").asText(), node.get("name").asText(), node.get("industry").asText(),
                    node.path("description").asText(null), true, fields));
            }
        }
        loaded.sort((a, b) -> a.name().compareTo(b.name()));
        loaded.forEach((template) -> builtIn.put(template.key(), template));
    }

    // ---- templates ---------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<TemplateView> templates(User user) {
        List<TemplateView> all = new ArrayList<>();
        templates.findByTenantIdOrderByNameAsc(user.getTenant().getId()).stream().filter((row) -> !row.isArchived()).map(Forms::view).forEach(all::add);
        all.addAll(builtIn.values());
        return all;
    }

    @Transactional
    public TemplateView saveTemplate(User user, Long id, TemplateInput input) {
        requireOffice(user);
        FormRows.Template row = id == null ? new FormRows.Template() : companyTemplate(user, id);
        row.setTenantId(user.getTenant().getId());
        row.setName(required(input.name(), 120, "Lomakkeen nimi"));
        row.setDescription(optional(input.description(), 500, "Kuvaus"));
        List<Field> fields = normalise(input.fields());
        checkFields(fields);
        row.setFieldsJson(write(fields));
        row.setUpdatedAt(Instant.now());
        templates.save(row);
        return view(row);
    }

    /** Hides a company template from new forms; forms already filled with it keep their copy. */
    @Transactional
    public void archiveTemplate(User user, Long id) {
        requireOffice(user);
        companyTemplate(user, id).setArchived(true);
    }

    // ---- forms on a job ----------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<FormView> forms(User user, Long projectId) {
        project(user, projectId);
        return forms.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(Forms::view).toList();
    }

    @Transactional
    public FormView start(User user, Long projectId, String templateKey) {
        requireWriter(user);
        project(user, projectId);
        TemplateView template = template(user, templateKey);
        FormRows.JobForm form = new FormRows.JobForm();
        form.setTenantId(user.getTenant().getId());
        form.setProjectId(projectId);
        form.setTemplateKey(template.key());
        form.setName(template.name());
        form.setFieldsJson(write(template.fields()));
        form.setCreatedByName(name(user));
        form.setUpdatedByName(name(user));
        forms.save(form);
        return view(form);
    }

    /**
     * Saves some of a form's values (the phone sends each field as it is filled). A done form is
     * changed only by office users, who can also reopen it.
     */
    @Transactional
    public FormView save(User user, Long projectId, Long formId, Map<String, Object> values) {
        requireWriter(user);
        FormRows.JobForm form = form(user, projectId, formId);
        if (form.getStatus().equals("DONE") && !user.getRole().actsForOthers()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lomake on valmis. Toimisto voi avata sen uudelleen.");
        }
        List<Field> fields = read(form.getFieldsJson());
        ObjectNode stored = (ObjectNode) readTree(form.getValuesJson());
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Field field = fields.stream().filter((item) -> item.key().equals(entry.getKey())).findFirst()
                .orElseThrow(() -> bad("Tuntematon kenttä: " + entry.getKey()));
            JsonNode value = JSON.valueToTree(entry.getValue());
            if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank()) || (value.isArray() && value.isEmpty())) {
                stored.remove(field.key());
            } else {
                stored.set(field.key(), checkValue(field, value, projectId));
            }
        }
        form.setValuesJson(stored.toString());
        form.setUpdatedByName(name(user));
        form.setUpdatedAt(Instant.now());
        return view(form);
    }

    @Transactional
    public FormView complete(User user, Long projectId, Long formId) {
        requireWriter(user);
        FormRows.JobForm form = form(user, projectId, formId);
        List<String> missing = missing(read(form.getFieldsJson()), readTree(form.getValuesJson()));
        if (!missing.isEmpty()) throw bad("Täytä vielä: " + String.join(", ", missing) + ".");
        form.setStatus("DONE");
        form.setCompletedAt(Instant.now());
        form.setUpdatedByName(name(user));
        audit.record("job.form_done", "Project", projectId, form.getName());
        return view(form);
    }

    @Transactional
    public FormView reopen(User user, Long projectId, Long formId) {
        requireOffice(user);
        FormRows.JobForm form = form(user, projectId, formId);
        form.setStatus("DRAFT");
        form.setCompletedAt(null);
        audit.record("job.form_reopened", "Project", projectId, form.getName());
        return view(form);
    }

    /** A draft can be deleted by anyone who may write; a done form only by office users. */
    @Transactional
    public void delete(User user, Long projectId, Long formId) {
        requireWriter(user);
        FormRows.JobForm form = form(user, projectId, formId);
        if (form.getStatus().equals("DONE")) requireOffice(user);
        forms.delete(form);
        audit.record("job.form_deleted", "Project", projectId, form.getName());
    }

    /** Demo data: a filled form on a job, done or not. Values are trusted (they come from code). */
    public void createFilled(long tenantId, long projectId, String templateKey, Map<String, Object> values, String by, boolean done) {
        TemplateView template = builtIn.get(templateKey);
        if (template == null) throw new IllegalArgumentException(templateKey);
        FormRows.JobForm form = new FormRows.JobForm();
        form.setTenantId(tenantId);
        form.setProjectId(projectId);
        form.setTemplateKey(template.key());
        form.setName(template.name());
        form.setFieldsJson(write(template.fields()));
        form.setValuesJson(write(values));
        form.setCreatedByName(by);
        form.setUpdatedByName(by);
        if (done) {
            form.setStatus("DONE");
            form.setCompletedAt(Instant.now().minusSeconds(86_400));
        }
        forms.save(form);
    }

    @Transactional(readOnly = true)
    public int[] counts(Long projectId) {
        List<FormRows.JobForm> rows = forms.findByProjectIdOrderByCreatedAtDesc(projectId);
        return new int[] {(int) rows.stream().filter((row) -> row.getStatus().equals("DONE")).count(), rows.size()};
    }

    // ---- values ------------------------------------------------------------------------------

    private JsonNode checkValue(Field field, JsonNode value, Long projectId) {
        String label = field.label();
        switch (field.type()) {
            case "text":
            case "textarea": {
                String text = value.asText().trim();
                if (text.length() > (field.type().equals("text") ? 300 : 4000)) throw bad(label + ": teksti on liian pitkä.");
                return JSON.valueToTree(text);
            }
            case "number": {
                double number;
                try {
                    number = value.isNumber() ? value.asDouble() : Double.parseDouble(value.asText().replace(',', '.').trim());
                } catch (NumberFormatException e) {
                    throw bad(label + ": kirjoita luku.");
                }
                if (!Double.isFinite(number) || Math.abs(number) > 1e9) throw bad(label + ": tarkista luku.");
                return JSON.valueToTree(number);
            }
            case "yesno":
                if (!value.isBoolean()) throw bad(label + ": valitse kyllä tai ei.");
                return value;
            case "choice":
                if (field.options() == null || !field.options().contains(value.asText())) throw bad(label + ": valitse jokin vaihtoehdoista.");
                return value;
            case "date":
                try {
                    return JSON.valueToTree(LocalDate.parse(value.asText()).toString());
                } catch (Exception e) {
                    throw bad(label + ": tarkista päivämäärä.");
                }
            case "photo": {
                if (!value.isArray() || value.size() > 20) throw bad(label + ": enintään 20 kuvaa.");
                Set<Long> own = new HashSet<>();
                files.listOf(projectId).forEach((file) -> own.add(file.id()));
                for (JsonNode id : value) {
                    if (!id.canConvertToLong() || !own.contains(id.asLong())) throw bad(label + ": kuvaa ei löydy tältä työltä.");
                }
                return value;
            }
            case "signature": {
                String data = value.asText();
                if (!data.startsWith("data:image/png;base64,") || data.length() > 700_000) throw bad(label + ": allekirjoitus puuttuu tai on liian suuri.");
                return value;
            }
            default:
                throw bad(label + ": tätä kenttää ei täytetä.");
        }
    }

    static List<String> missing(List<Field> fields, JsonNode values) {
        List<String> missing = new ArrayList<>();
        for (Field field : fields) {
            if (!field.required() || field.type().equals("heading")) continue;
            JsonNode value = values.get(field.key());
            if (value == null || value.isNull() || (value.isArray() && value.isEmpty()) || (value.isTextual() && value.asText().isBlank())) {
                missing.add(field.label());
            }
        }
        return missing;
    }

    private static List<Field> normalise(List<Field> fields) {
        if (fields == null) return List.of();
        List<Field> result = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int index = 0;
        for (Field field : fields) {
            index++;
            String key = field.key() == null || field.key().isBlank() ? "f" + index : field.key().trim();
            while (!keys.add(key)) key = key + "_" + index;
            List<String> options = field.options() == null ? null : field.options().stream().filter(Objects::nonNull).map(String::trim)
                .filter((option) -> !option.isEmpty()).distinct().toList();
            result.add(new Field(key, field.type(), field.label() == null ? "" : field.label().trim(), field.required(),
                field.unit() == null || field.unit().isBlank() ? null : field.unit().trim(), options, field.help()));
        }
        return result;
    }

    private static void checkFields(List<Field> fields) {
        if (fields == null || fields.isEmpty()) throw bad("Lisää lomakkeelle vähintään yksi kenttä.");
        if (fields.size() > MAX_FIELDS) throw bad("Lomakkeella voi olla enintään " + MAX_FIELDS + " kenttää.");
        for (Field field : fields) {
            if (!FIELD_TYPES.contains(field.type())) throw bad("Tuntematon kenttätyyppi: " + field.type());
            if (field.label() == null || field.label().isBlank()) throw bad("Jokaisella kentällä pitää olla nimi.");
            if (field.label().length() > 200) throw bad("Kentän nimi on liian pitkä.");
            if (field.type().equals("choice") && (field.options() == null || field.options().size() < 2)) {
                throw bad(field.label() + ": valintakentällä pitää olla vähintään kaksi vaihtoehtoa.");
            }
            if (!field.key().matches("[A-Za-z0-9_]{1,40}")) throw bad("Virheellinen kentän tunniste: " + field.key());
        }
    }

    // ---- helpers -----------------------------------------------------------------------------

    private TemplateView template(User user, String key) {
        if (key == null) throw bad("Valitse lomakepohja.");
        if (builtIn.containsKey(key)) return builtIn.get(key);
        if (key.startsWith("company:")) {
            try {
                FormRows.Template row = companyTemplate(user, Long.parseLong(key.substring(8)));
                if (row.isArchived()) throw bad("Lomakepohja on poistettu käytöstä.");
                return view(row);
            } catch (NumberFormatException e) {
                throw notFound("Lomakepohjaa ei löydy.");
            }
        }
        throw notFound("Lomakepohjaa ei löydy.");
    }

    private FormRows.Template companyTemplate(User user, Long id) {
        return templates.findById(id).filter((row) -> row.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> notFound("Lomakepohjaa ei löydy."));
    }

    private FormRows.JobForm form(User user, Long projectId, Long formId) {
        project(user, projectId);
        return forms.findById(formId).filter((row) -> row.getProjectId().equals(projectId)).orElseThrow(() -> notFound("Lomaketta ei löydy."));
    }

    private void project(User user, Long projectId) {
        projects.findByIdAndTenantId(projectId, user.getTenant().getId()).orElseThrow(() -> notFound("Työtä ei löydy."));
    }

    private static TemplateView view(FormRows.Template row) {
        return new TemplateView("company:" + row.getId(), row.getName(), "OMA", row.getDescription(), false, read(row.getFieldsJson()));
    }

    private static FormView view(FormRows.JobForm row) {
        List<Field> fields = read(row.getFieldsJson());
        JsonNode values = readTree(row.getValuesJson());
        Map<String, Object> map = JSON.convertValue(values, new TypeReference<Map<String, Object>>() { });
        return new FormView(row.getId(), row.getTemplateKey(), row.getName(), row.getStatus(), fields, map, row.getCreatedByName(),
            row.getUpdatedByName(), row.getCompletedAt(), row.getUpdatedAt(), missing(fields, values));
    }

    private static List<Field> read(String json) {
        try {
            return JSON.readValue(json, new TypeReference<List<Field>>() { });
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode readTree(String json) {
        try {
            JsonNode node = JSON.readTree(json == null || json.isBlank() ? "{}" : json);
            return node.isObject() ? node : JSON.createObjectNode();
        } catch (IOException e) {
            return JSON.createObjectNode();
        }
    }

    private static String write(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void requireWriter(User user) {
        if (user.getRole() == Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sinulla on lukuoikeus, joten et voi muuttaa tietoja.");
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tämä on toimiston tehtävä.");
    }

    private static String name(User user) {
        return (user.getFirstName() + " " + user.getLastName()).trim();
    }

    private static String required(String value, int max, String field) {
        if (value == null || value.isBlank()) throw bad(field + " puuttuu.");
        if (value.trim().length() > max) throw bad(field + " on liian pitkä.");
        return value.trim();
    }

    private static String optional(String value, int max, String field) {
        return value == null || value.isBlank() ? null : required(value, max, field);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
