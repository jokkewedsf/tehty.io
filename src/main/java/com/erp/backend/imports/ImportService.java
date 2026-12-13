package com.erp.backend.imports;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.AuditService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The import wizard: analyse a file (headers, sample, suggested mapping), preview what each row would
 * do (create, update, unchanged, duplicate in the file, or error), import in one transaction, and
 * roll a whole import back. The preview and the import run the same checks, so the import does
 * exactly what the preview showed. Office users only.
 */
@Service
public class ImportService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern COMPANY_NAME = Pattern.compile("(?i)(^|\\s)(oy|oyj|ab|ky|tmi|ry|osk|as oy|asunto oy|kiinteistö oy|kiint oy|ltd|inc|gmbh)(\\s|\\.|,|$)");
    private static final int SAMPLE_ROWS = 8;

    public record FieldInfo(String key, String label, boolean required) {
    }

    public record SavedMapping(Long id, String name, Map<String, Integer> columns, boolean matchesFile) {
    }

    public record Analysis(String fileName, String kind, List<String> headers, List<List<String>> sample, int rowCount, Map<String, Integer> suggested,
                           String suggestedFrom, List<FieldInfo> fields, List<SavedMapping> saved) {
    }

    public record RowResult(int line, String action, List<String> messages, Map<String, Object> values, Long existingId, String existingName,
                            List<String> changedFields) {
    }

    public record Preview(int total, int create, int update, int unchanged, int duplicate, int error, List<RowResult> rows) {
    }

    public record BatchView(Long id, String kind, String fileName, String status, int created, int updated, int skipped, int errors,
                            String createdByName, Instant createdAt, Instant rolledBackAt, String rolledBackByName, String rollbackNote) {
        static BatchView of(ImportRows.Batch b) {
            return new BatchView(b.getId(), b.getKind(), b.getFileName(), b.getStatus(), b.getCreatedCount(), b.getUpdatedCount(), b.getSkippedCount(),
                b.getErrorCount(), b.getCreatedByName(), b.getCreatedAt(), b.getRolledBackAt(), b.getRolledBackByName(), b.getRollbackNote());
        }
    }

    private final CustomerRepository customers;
    private final MaterialRepository materials;
    private final TenantRepository tenants;
    private final ImportBatchRepository batches;
    private final ImportChangeRepository changes;
    private final ImportMappingRepository mappings;
    private final AuditService audit;

    public ImportService(CustomerRepository customers, MaterialRepository materials, TenantRepository tenants, ImportBatchRepository batches,
                         ImportChangeRepository changes, ImportMappingRepository mappings, AuditService audit) {
        this.customers = customers;
        this.materials = materials;
        this.tenants = tenants;
        this.batches = batches;
        this.changes = changes;
        this.mappings = mappings;
        this.audit = audit;
    }

    // ---- analyse ----

    @Transactional(readOnly = true)
    public Analysis analyse(User user, ImportKind kind, ImportFile file) {
        requireOffice(user);
        String signature = signature(file.headers());
        List<SavedMapping> saved = mappings.findByTenantIdAndKindOrderByUpdatedAtDesc(user.getTenant().getId(), kind.name()).stream()
            .map((m) -> new SavedMapping(m.getId(), m.getName(), columns(m.getMappingJson(), file.headers().size()), m.getHeaderSignature().equals(signature)))
            .toList();
        Map<String, Integer> suggested = new LinkedHashMap<>();
        String from = "AUTO";
        SavedMapping match = saved.stream().filter(SavedMapping::matchesFile).findFirst().orElse(null);
        if (match != null) {
            suggested.putAll(match.columns());
            from = "SAVED:" + match.name();
        } else {
            for (int i = 0; i < file.headers().size(); i++) {
                ImportKind.Field field = kind.guess(file.headers().get(i));
                if (field != null && !suggested.containsKey(field.key())) suggested.put(field.key(), i);
            }
        }
        List<FieldInfo> fields = kind.fields().stream().map((f) -> new FieldInfo(f.key(), f.label(), f.required())).toList();
        return new Analysis(file.fileName(), kind.name(), file.headers(), file.rows().subList(0, Math.min(SAMPLE_ROWS, file.rows().size())),
            file.rows().size(), suggested, from, fields, saved);
    }

    // ---- preview ----

    @Transactional(readOnly = true)
    public Preview preview(User user, ImportKind kind, ImportFile file, Map<String, Integer> mapping) {
        requireOffice(user);
        return plan(user.getTenant().getId(), kind, file, checked(kind, file, mapping)).preview();
    }

    /** The planned rows, with the existing records they update. */
    private record Plan(Preview preview, Map<Integer, Object> existing) {
    }

    private Plan plan(Long tenantId, ImportKind kind, ImportFile file, Map<String, Integer> mapping) {
        List<RowResult> results = new ArrayList<>();
        Map<Integer, Object> existingByLine = new HashMap<>();
        Map<String, Integer> seen = new HashMap<>();
        int create = 0, update = 0, unchanged = 0, duplicate = 0, error = 0;

        Map<String, Customer> customersByBusinessId = new HashMap<>();
        Map<String, Customer> customersByName = new HashMap<>();
        Map<String, Material> materialsBySku = new HashMap<>();
        if (kind == ImportKind.CUSTOMERS) {
            for (Customer c : customers.findByTenantId(tenantId)) {
                if (c.getBusinessId() != null) customersByBusinessId.putIfAbsent(c.getBusinessId(), c);
                customersByName.putIfAbsent(nameKey(c.getName()), c);
            }
        } else {
            for (Material m : materials.findByTenantId(tenantId)) materialsBySku.putIfAbsent(m.getSku().toLowerCase(Locale.ROOT), m);
        }

        for (int i = 0; i < file.rows().size(); i++) {
            List<String> row = file.rows().get(i);
            int line = i + 2;
            List<String> messages = new ArrayList<>();
            Map<String, Object> values = kind == ImportKind.CUSTOMERS ? customerValues(file, row, mapping, messages) : materialValues(file, row, mapping, messages);
            if (!messages.isEmpty()) {
                results.add(new RowResult(line, "ERROR", messages, values, null, null, List.of()));
                error++;
                continue;
            }
            String key = kind == ImportKind.CUSTOMERS
                ? (values.get("businessId") != null ? "y:" + values.get("businessId") : "n:" + nameKey((String) values.get("name")))
                : "s:" + ((String) values.get("sku")).toLowerCase(Locale.ROOT);
            Integer first = seen.putIfAbsent(key, line);
            if (first != null) {
                results.add(new RowResult(line, "DUPLICATE", List.of("Sama " + (kind == ImportKind.CUSTOMERS ? "asiakas" : "tuotekoodi") + " on jo rivillä " + first + "."),
                    values, null, null, List.of()));
                duplicate++;
                continue;
            }
            Object existing;
            if (kind == ImportKind.CUSTOMERS) {
                Customer c = values.get("businessId") != null ? customersByBusinessId.get((String) values.get("businessId")) : null;
                if (c == null) c = customersByName.get(nameKey((String) values.get("name")));
                existing = c;
            } else {
                existing = materialsBySku.get(((String) values.get("sku")).toLowerCase(Locale.ROOT));
            }
            if (existing == null) {
                results.add(new RowResult(line, "CREATE", List.of(), values, null, null, List.of()));
                create++;
                continue;
            }
            List<String> changed = kind == ImportKind.CUSTOMERS ? changedCustomer((Customer) existing, values) : changedMaterial((Material) existing, values);
            Long id = existing instanceof Customer c ? c.getId() : ((Material) existing).getId();
            String name = existing instanceof Customer c ? c.getName() : ((Material) existing).getName();
            if (changed.isEmpty()) {
                results.add(new RowResult(line, "UNCHANGED", List.of(), values, id, name, List.of()));
                unchanged++;
            } else {
                results.add(new RowResult(line, "UPDATE", List.of(), values, id, name, changed));
                existingByLine.put(line, existing);
                update++;
            }
        }
        return new Plan(new Preview(results.size(), create, update, unchanged, duplicate, error, results), existingByLine);
    }

    private Map<String, Object> customerValues(ImportFile file, List<String> row, Map<String, Integer> mapping, List<String> messages) {
        Map<String, Object> v = new LinkedHashMap<>();
        String name = ImportFormats.text(file.value(row, mapping.get("name")));
        if (name == null) messages.add("Nimi puuttuu.");
        else if (name.length() > 255) messages.add("Nimi on liian pitkä.");
        v.put("name", name);
        read(messages, v, "businessId", () -> ImportFormats.businessId(file.value(row, mapping.get("businessId"))));
        read(messages, v, "email", () -> ImportFormats.email(file.value(row, mapping.get("email"))));
        read(messages, v, "phone", () -> ImportFormats.phone(file.value(row, mapping.get("phone"))));
        read(messages, v, "website", () -> ImportFormats.text(file.value(row, mapping.get("website"))));
        read(messages, v, "notes", () -> ImportFormats.text(file.value(row, mapping.get("notes"))));
        // Address: "Katu 1, 33100 Tampere" in one column, or street / postal code / city in their own.
        String street = ImportFormats.text(file.value(row, mapping.get("address")));
        String postal = null;
        String city = ImportFormats.text(file.value(row, mapping.get("city")));
        try {
            postal = ImportFormats.postalCode(file.value(row, mapping.get("postalCode")));
        } catch (ImportFormats.Invalid e) {
            messages.add(e.getMessage());
        }
        if (street != null && postal == null) {
            String[] parts = ImportFormats.splitAddress(street);
            if (parts != null) {
                street = parts[0];
                postal = parts[1];
                if (city == null) city = parts[2];
            }
        }
        if (street != null || postal != null || city != null) {
            String tail = (postal == null ? "" : postal) + (city == null ? "" : (postal == null ? "" : " ") + city);
            v.put("address", street == null ? (tail.isBlank() ? null : tail) : tail.isBlank() ? street : street + ", " + tail);
            v.put("city", city);
        }
        String type = ImportFormats.text(file.value(row, mapping.get("type")));
        CustomerType parsed = type == null ? null : customerType(type);
        if (type != null && parsed == null) messages.add("Asiakastyyppi \"" + type + "\" ei ole yritys, yksityinen tai julkinen.");
        if (parsed == null) parsed = v.get("businessId") != null || (name != null && COMPANY_NAME.matcher(name).find()) ? CustomerType.COMPANY : CustomerType.PRIVATE;
        v.put("type", parsed.name());
        return v;
    }

    private Map<String, Object> materialValues(ImportFile file, List<String> row, Map<String, Integer> mapping, List<String> messages) {
        Map<String, Object> v = new LinkedHashMap<>();
        String sku = ImportFormats.text(file.value(row, mapping.get("sku")));
        String name = ImportFormats.text(file.value(row, mapping.get("name")));
        if (sku == null) messages.add("Tuotekoodi puuttuu.");
        else if (sku.length() > 100) messages.add("Tuotekoodi on liian pitkä.");
        if (name == null) messages.add("Nimi puuttuu.");
        v.put("sku", sku);
        v.put("name", name);
        read(messages, v, "category", () -> ImportFormats.text(file.value(row, mapping.get("category"))));
        read(messages, v, "supplier", () -> ImportFormats.text(file.value(row, mapping.get("supplier"))));
        read(messages, v, "purchasePrice", () -> money(ImportFormats.decimal(file.value(row, mapping.get("purchasePrice"))), "Ostohinta"));
        read(messages, v, "salesPrice", () -> money(ImportFormats.decimal(file.value(row, mapping.get("salesPrice"))), "Myyntihinta"));
        read(messages, v, "vat", () -> ImportFormats.vat(file.value(row, mapping.get("vat"))));
        if (v.get("purchasePrice") != null && v.get("salesPrice") != null
            && ((BigDecimal) v.get("salesPrice")).compareTo((BigDecimal) v.get("purchasePrice")) < 0) {
            // Allowed, but worth seeing: shown as a note, not an error.
            v.put("note", "Myyntihinta on ostohintaa pienempi.");
        }
        return v;
    }

    private static BigDecimal money(BigDecimal value, String label) {
        if (value == null) return null;
        if (value.signum() < 0) throw new ImportFormats.Invalid(label + " ei voi olla negatiivinen.");
        if (value.compareTo(BigDecimal.valueOf(10_000_000)) >= 0) throw new ImportFormats.Invalid(label + " on liian suuri.");
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static void read(List<String> messages, Map<String, Object> values, String key, java.util.function.Supplier<Object> reader) {
        try {
            Object value = reader.get();
            if (value != null) values.put(key, value);
        } catch (ImportFormats.Invalid e) {
            messages.add(e.getMessage());
        }
    }

    private static CustomerType customerType(String raw) {
        String t = raw.toLowerCase(Locale.ROOT);
        if (t.matches(".*(yritys|yhtiö|company|business|taloyhtiö|as oy|företag|bostadsbolag|b2b).*") || t.equals("oy")) return CustomerType.COMPANY;
        if (t.matches(".*(yksityi|kuluttaja|henkilö|private|person|privat|b2c).*")) return CustomerType.PRIVATE;
        if (t.matches(".*(julki|kunta|kaupunki|valtio|government|public|kommun|offentlig).*")) return CustomerType.GOVERNMENT;
        return null;
    }

    private static List<String> changedCustomer(Customer c, Map<String, Object> v) {
        List<String> changed = new ArrayList<>();
        diff(changed, "Nimi", c.getName(), v.get("name"));
        diff(changed, "Y-tunnus", c.getBusinessId(), v.get("businessId"));
        diff(changed, "Sähköposti", c.getEmail(), v.get("email"));
        diff(changed, "Puhelin", c.getPhone(), v.get("phone"));
        diff(changed, "Osoite", c.getAddress(), v.get("address"));
        diff(changed, "Postitoimipaikka", c.getCity(), v.get("city"));
        diff(changed, "Verkkosivut", c.getWebsite(), v.get("website"));
        diff(changed, "Lisätiedot", c.getDescription(), v.get("notes"));
        return changed;
    }

    private static List<String> changedMaterial(Material m, Map<String, Object> v) {
        List<String> changed = new ArrayList<>();
        diff(changed, "Nimi", m.getName(), v.get("name"));
        diff(changed, "Tuoteryhmä", m.getCategory(), v.get("category"));
        diff(changed, "Toimittaja", m.getSupplier(), v.get("supplier"));
        diff(changed, "Ostohinta", m.getPurchasePrice(), v.get("purchasePrice"));
        diff(changed, "Myyntihinta", m.getSalesPrice(), v.get("salesPrice"));
        diff(changed, "ALV", m.getVat(), v.get("vat"));
        return changed;
    }

    /** A field counts as changed only when the file has a value for it: empty cells never erase data. */
    private static void diff(List<String> changed, String label, Object current, Object incoming) {
        if (incoming == null) return;
        if (current instanceof BigDecimal a && incoming instanceof BigDecimal b) {
            if (a.compareTo(b) != 0) changed.add(label);
        } else if (!Objects.equals(current, incoming)) {
            changed.add(label);
        }
    }

    // ---- import ----

    @Transactional
    public BatchView commit(User user, ImportKind kind, ImportFile file, Map<String, Integer> mapping, String saveAs) {
        requireOffice(user);
        Long tenantId = user.getTenant().getId();
        Map<String, Integer> checked = checked(kind, file, mapping);
        Plan plan = plan(tenantId, kind, file, checked);
        Tenant tenant = tenants.findById(tenantId).orElseThrow();

        ImportRows.Batch batch = new ImportRows.Batch();
        batch.setTenantId(tenantId);
        batch.setKind(kind.name());
        batch.setFileName(file.fileName());
        batch.setStatus("IMPORTED");
        batch.setCreatedByName(name(user));
        batch.setCreatedCount(plan.preview().create());
        batch.setUpdatedCount(plan.preview().update());
        batch.setSkippedCount(plan.preview().unchanged() + plan.preview().duplicate());
        batch.setErrorCount(plan.preview().error());
        batch = batches.save(batch);

        for (RowResult row : plan.preview().rows()) {
            if (row.action().equals("CREATE")) {
                Long id = kind == ImportKind.CUSTOMERS ? createCustomer(tenant, row.values()) : createMaterial(tenant, row.values());
                change(batch, id, "CREATED", null);
            } else if (row.action().equals("UPDATE")) {
                Object existing = plan.existing().get(row.line());
                if (existing instanceof Customer c) {
                    change(batch, c.getId(), "UPDATED", snapshot(c));
                    applyCustomer(c, row.values());
                } else if (existing instanceof Material m) {
                    change(batch, m.getId(), "UPDATED", snapshot(m));
                    applyMaterial(m, row.values());
                }
            }
        }
        if (saveAs != null && !saveAs.isBlank()) saveMapping(tenantId, kind, saveAs.strip(), file.headers(), checked);
        audit.record("IMPORT", "ImportBatch", batch.getId(), kind.name() + " " + file.fileName() + ": " + batch.getCreatedCount() + " new, "
            + batch.getUpdatedCount() + " updated, " + batch.getSkippedCount() + " skipped, " + batch.getErrorCount() + " errors");
        return BatchView.of(batch);
    }

    private Long createCustomer(Tenant tenant, Map<String, Object> v) {
        Customer c = new Customer();
        c.setTenant(tenant);
        c.setStatus(CustomerStatus.ACTIVE);
        c.setCreatedAt(LocalDateTime.now());
        c.setName((String) v.get("name"));
        applyCustomer(c, v);
        return customers.save(c).getId();
    }

    private void applyCustomer(Customer c, Map<String, Object> v) {
        if (v.get("name") != null) c.setName((String) v.get("name"));
        if (c.getType() == null || v.get("type") != null) c.setType(CustomerType.valueOf((String) v.get("type")));
        if (v.get("businessId") != null) c.setBusinessId((String) v.get("businessId"));
        if (v.get("email") != null) c.setEmail((String) v.get("email"));
        if (v.get("phone") != null) c.setPhone((String) v.get("phone"));
        if (v.get("address") != null) c.setAddress((String) v.get("address"));
        if (v.get("city") != null) c.setCity((String) v.get("city"));
        if (v.get("website") != null) c.setWebsite((String) v.get("website"));
        if (v.get("notes") != null) c.setDescription((String) v.get("notes"));
        c.setUpdatedAt(LocalDateTime.now());
        customers.save(c);
    }

    private Long createMaterial(Tenant tenant, Map<String, Object> v) {
        Material m = new Material();
        m.setTenant(tenant);
        m.setSku((String) v.get("sku"));
        m.setName((String) v.get("name"));
        m.setPurchasePrice(BigDecimal.ZERO);
        m.setSalesPrice(BigDecimal.ZERO);
        m.setVat(new BigDecimal("25.50"));
        m.setStockQuantity(BigDecimal.ZERO);
        m.setReorderPoint(BigDecimal.ZERO);
        m.setSupplier("Toimittaja");
        m.setNotes("Tuotu tiedostosta");
        m.setCreatedAt(LocalDateTime.now());
        applyMaterial(m, v);
        return materials.save(m).getId();
    }

    private void applyMaterial(Material m, Map<String, Object> v) {
        if (v.get("name") != null) m.setName((String) v.get("name"));
        if (v.get("category") != null) m.setCategory((String) v.get("category"));
        if (v.get("supplier") != null) m.setSupplier((String) v.get("supplier"));
        if (v.get("purchasePrice") != null) m.setPurchasePrice((BigDecimal) v.get("purchasePrice"));
        if (v.get("salesPrice") != null) m.setSalesPrice((BigDecimal) v.get("salesPrice"));
        if (v.get("vat") != null) m.setVat((BigDecimal) v.get("vat"));
        m.setUpdatedAt(LocalDateTime.now());
        materials.save(m);
    }

    private void change(ImportRows.Batch batch, Long entityId, String action, Map<String, Object> before) {
        ImportRows.Change change = new ImportRows.Change();
        change.setTenantId(batch.getTenantId());
        change.setBatchId(batch.getId());
        change.setEntityId(entityId);
        change.setAction(action);
        try {
            change.setBeforeJson(before == null ? null : JSON.writeValueAsString(before));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        changes.save(change);
    }

    private static Map<String, Object> snapshot(Customer c) {
        Map<String, Object> s = new HashMap<>();
        s.put("name", c.getName());
        s.put("type", c.getType() == null ? null : c.getType().name());
        s.put("businessId", c.getBusinessId());
        s.put("email", c.getEmail());
        s.put("phone", c.getPhone());
        s.put("address", c.getAddress());
        s.put("city", c.getCity());
        s.put("website", c.getWebsite());
        s.put("notes", c.getDescription());
        return s;
    }

    private static Map<String, Object> snapshot(Material m) {
        Map<String, Object> s = new HashMap<>();
        s.put("name", m.getName());
        s.put("category", m.getCategory());
        s.put("supplier", m.getSupplier());
        s.put("purchasePrice", m.getPurchasePrice().toPlainString());
        s.put("salesPrice", m.getSalesPrice().toPlainString());
        s.put("vat", m.getVat().toPlainString());
        return s;
    }

    // ---- rollback ----

    /**
     * Undoes an import: restores updated records as they were before it and removes records it
     * created. A created record that is already in use (a customer with jobs, a material on a job)
     * is kept, and the note says how many.
     */
    @Transactional
    public BatchView rollback(User user, long batchId) {
        requireOffice(user);
        ImportRows.Batch batch = batches.findById(batchId).filter((b) -> b.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tuontia ei löydy."));
        if (!batch.getStatus().equals("IMPORTED")) throw new ResponseStatusException(HttpStatus.CONFLICT, "Tuonti on jo peruttu.");
        Long tenantId = batch.getTenantId();
        int restored = 0, removed = 0, kept = 0, gone = 0;
        for (ImportRows.Change change : changes.findByBatchIdOrderByIdDesc(batch.getId())) {
            if (batch.getKind().equals(ImportKind.CUSTOMERS.name())) {
                Customer c = customers.findByIdAndTenantId(change.getEntityId(), tenantId).orElse(null);
                if (c == null) { gone++; continue; }
                if (change.getAction().equals("UPDATED")) {
                    Map<String, Object> before = before(change);
                    c.setName((String) before.get("name"));
                    c.setType(before.get("type") == null ? CustomerType.COMPANY : CustomerType.valueOf((String) before.get("type")));
                    c.setBusinessId((String) before.get("businessId"));
                    c.setEmail((String) before.get("email"));
                    c.setPhone((String) before.get("phone"));
                    c.setAddress((String) before.get("address"));
                    c.setCity((String) before.get("city"));
                    c.setWebsite((String) before.get("website"));
                    c.setDescription((String) before.get("notes"));
                    c.setUpdatedAt(LocalDateTime.now());
                    customers.save(c);
                    restored++;
                } else if (removable(c)) {
                    customers.delete(c);
                    removed++;
                } else {
                    kept++;
                }
            } else {
                Material m = materials.findByIdAndTenantId(change.getEntityId(), tenantId).orElse(null);
                if (m == null) { gone++; continue; }
                if (change.getAction().equals("UPDATED")) {
                    Map<String, Object> before = before(change);
                    m.setName((String) before.get("name"));
                    m.setCategory((String) before.get("category"));
                    m.setSupplier((String) before.get("supplier"));
                    m.setPurchasePrice(new BigDecimal((String) before.get("purchasePrice")));
                    m.setSalesPrice(new BigDecimal((String) before.get("salesPrice")));
                    m.setVat(new BigDecimal((String) before.get("vat")));
                    m.setUpdatedAt(LocalDateTime.now());
                    materials.save(m);
                    restored++;
                } else if (materialInUse(m.getId())) {
                    kept++;
                } else {
                    materials.delete(m);
                    removed++;
                }
            }
        }
        materials.flush();
        customers.flush();
        batch.setStatus("ROLLED_BACK");
        batch.setRolledBackAt(Instant.now());
        batch.setRolledBackByName(name(user));
        batch.setRollbackNote("Palautettu " + restored + ", poistettu " + removed + (kept > 0 ? ", jätetty " + kept + " käytössä olevaa" : "")
            + (gone > 0 ? ", " + gone + " oli jo poistettu" : "") + ".");
        audit.record("IMPORT_ROLLED_BACK", "ImportBatch", batch.getId(), batch.getRollbackNote());
        return BatchView.of(batches.save(batch));
    }

    private boolean removable(Customer c) {
        return (c.getProjects() == null || c.getProjects().isEmpty()) && (c.getQuotes() == null || c.getQuotes().isEmpty());
    }

    private boolean materialInUse(Long materialId) {
        Long used = materials.countUses(materialId);
        return used != null && used > 0;
    }

    private static Map<String, Object> before(ImportRows.Change change) {
        try {
            return JSON.readValue(change.getBeforeJson(), new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional(readOnly = true)
    public List<BatchView> history(User user) {
        requireOffice(user);
        return batches.findTop50ByTenantIdOrderByCreatedAtDesc(user.getTenant().getId()).stream().map(BatchView::of).toList();
    }

    // ---- mappings ----

    private void saveMapping(Long tenantId, ImportKind kind, String name, List<String> headers, Map<String, Integer> mapping) {
        if (name.length() > 120) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nimi on liian pitkä.");
        ImportRows.Mapping row = mappings.findByTenantIdAndKindOrderByUpdatedAtDesc(tenantId, kind.name()).stream()
            .filter((m) -> m.getName().equalsIgnoreCase(name)).findFirst().orElseGet(ImportRows.Mapping::new);
        row.setTenantId(tenantId);
        row.setKind(kind.name());
        row.setName(name);
        row.setHeaderSignature(signature(headers));
        try {
            row.setMappingJson(JSON.writeValueAsString(mapping));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        row.setUpdatedAt(Instant.now());
        mappings.save(row);
    }

    @Transactional
    public void deleteMapping(User user, long id) {
        requireOffice(user);
        ImportRows.Mapping row = mappings.findById(id).filter((m) -> m.getTenantId().equals(user.getTenant().getId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tallennettua sarakejärjestystä ei löydy."));
        mappings.delete(row);
    }

    private static Map<String, Integer> columns(String json, int width) {
        try {
            Map<String, Integer> map = JSON.readValue(json, new TypeReference<Map<String, Integer>>() { });
            map.values().removeIf((i) -> i == null || i < 0 || i >= width);
            return map;
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** The mapping with only known fields and existing columns; required fields must be mapped. */
    private static Map<String, Integer> checked(ImportKind kind, ImportFile file, Map<String, Integer> mapping) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (mapping != null) {
            mapping.forEach((key, column) -> {
                if (kind.field(key) == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tuntematon kenttä " + key + ".");
                if (column != null && column >= 0) {
                    if (column >= file.headers().size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Saraketta " + (column + 1) + " ei ole.");
                    if (result.containsValue(column)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sarake \"" + file.headers().get(column) + "\" on valittu kahdesti.");
                    result.put(key, column);
                }
            });
        }
        for (ImportKind.Field field : kind.fields()) {
            if (field.required() && !result.containsKey(field.key())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse sarake kentälle " + field.label() + ".");
            }
        }
        return result;
    }

    static String signature(List<String> headers) {
        try {
            String joined = String.join("|", headers.stream().map(ImportFormats::normalizeHeader).toList());
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8))).substring(0, 64);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- templates ----

    /** A CSV template Excel opens directly: semicolons, UTF-8 with BOM, Finnish headers and one example row. */
    public static byte[] template(ImportKind kind) {
        String body = switch (kind) {
            case CUSTOMERS -> "Nimi;Asiakastyyppi;Y-tunnus;Sähköposti;Puhelin;Osoite;Postinumero;Postitoimipaikka;Verkkosivut;Lisätiedot\r\n"
                + "As Oy Esimerkkitalo;Yritys;0112038-9;isannointi@example.fi;040 123 4567;Esimerkkikatu 1;33100;Tampere;;Isännöitsijä Matti Malli\r\n";
            case MATERIALS -> "Tuotekoodi;Nimi;Tuoteryhmä;Toimittaja;Ostohinta (alv 0);Myyntihinta (alv 0);ALV %\r\n"
                + "LVI-1001;Palloventtiili DN20;Venttiilit;LVI-Tukku Oy;12,40;18,90;25,5\r\n";
        };
        byte[] text = body.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[text.length + 3];
        out[0] = (byte) 0xEF;
        out[1] = (byte) 0xBB;
        out[2] = (byte) 0xBF;
        System.arraycopy(text, 0, out, 3, text.length);
        return out;
    }

    private static String nameKey(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9åäö]+", " ").strip();
    }

    private static void requireOffice(User user) {
        if (!user.getRole().actsForOthers()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tuonti on toimiston tehtävä.");
    }

    private static String name(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getEmail() : full;
    }
}
