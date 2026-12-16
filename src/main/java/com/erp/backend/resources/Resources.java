package com.erp.backend.resources;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.ProjectRepository;

/**
 * Kalusto (resources, as in Finago Ecom's "resursoi työvaiheille henkilöitä ja muita resursseja"):
 * the company's equipment and vehicles, and bookings of them on jobs for whole days. Two bookings of
 * the same resource may not overlap. Everyone sees the list and the bookings; field workers may book
 * for their jobs; the office keeps the list.
 */
@RestController
@PreAuthorize("hasRole('TECHNICIAN')")
public class Resources {

    public record Resource(Long id, String name, String kind, String identifier, String notes, boolean active) {
    }

    public record ResourceInput(String name, String kind, String identifier, String notes, Boolean active) {
    }

    public record Booking(Long id, Long resourceId, String resourceName, String resourceKind, Long projectId, String projectCode, String projectName,
                          LocalDate startDate, LocalDate endDate, String note, String createdByName) {
    }

    public record BookingInput(Long resourceId, LocalDate startDate, LocalDate endDate, String note) {
    }

    static final Set<String> KINDS = Set.of("EQUIPMENT", "VEHICLE", "OTHER");

    private final JdbcTemplate jdbc;
    private final ProjectRepository projects;

    public Resources(JdbcTemplate jdbc, ProjectRepository projects) {
        this.jdbc = jdbc;
        this.projects = projects;
    }

    @GetMapping("/api/resources")
    public List<Resource> list(@CompanyId Long tenantId) {
        return jdbc.query("select * from resources where tenant_id = ? order by active desc, kind, name", (rs, i) -> new Resource(rs.getLong("id"),
            rs.getString("name"), rs.getString("kind"), rs.getString("identifier"), rs.getString("notes"), rs.getBoolean("active")), tenantId);
    }

    @PostMapping("/api/resources")
    @PreAuthorize("hasRole('OFFICE')")
    @Transactional
    public Resource create(@CompanyId Long tenantId, @RequestBody ResourceInput input) {
        ResourceInput in = clean(input);
        jdbc.update("insert into resources (tenant_id, name, kind, identifier, notes, active, created_at) values (?, ?, ?, ?, ?, ?, ?)",
            tenantId, in.name(), in.kind(), in.identifier(), in.notes(), in.active(), Timestamp.from(Instant.now()));
        return resource(tenantId, jdbc.queryForObject("select max(id) from resources where tenant_id = ?", Long.class, tenantId));
    }

    @PutMapping("/api/resources/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    @Transactional
    public Resource update(@CompanyId Long tenantId, @PathVariable Long id, @RequestBody ResourceInput input) {
        resource(tenantId, id);
        ResourceInput in = clean(input);
        jdbc.update("update resources set name = ?, kind = ?, identifier = ?, notes = ?, active = ? where id = ? and tenant_id = ?",
            in.name(), in.kind(), in.identifier(), in.notes(), in.active(), id, tenantId);
        return resource(tenantId, id);
    }

    @DeleteMapping("/api/resources/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@CompanyId Long tenantId, @PathVariable Long id) {
        resource(tenantId, id);
        jdbc.update("delete from resources where id = ? and tenant_id = ?", id, tenantId);
    }

    /** Bookings overlapping the period (all resources), or one job's bookings. */
    @GetMapping("/api/resources/bookings")
    public List<Booking> bookings(@CompanyId Long tenantId, @RequestParam(required = false) Long projectId,
                                  @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
                                  @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to) {
        StringBuilder sql = new StringBuilder("""
            select b.*, r.name as resource_name, r.kind as resource_kind, p.code as project_code, p.name as project_name
            from resource_bookings b join resources r on r.id = b.resource_id join projects p on p.id = b.project_id where b.tenant_id = ?""");
        List<Object> args = new java.util.ArrayList<>(List.of(tenantId));
        if (projectId != null) { sql.append(" and b.project_id = ?"); args.add(projectId); }
        if (from != null) { sql.append(" and b.end_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and b.start_date <= ?"); args.add(Date.valueOf(to)); }
        sql.append(" order by b.start_date, r.name");
        return jdbc.query(sql.toString(), (rs, i) -> new Booking(rs.getLong("id"), rs.getLong("resource_id"), rs.getString("resource_name"),
            rs.getString("resource_kind"), rs.getLong("project_id"), rs.getString("project_code"), rs.getString("project_name"),
            rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(), rs.getString("note"), rs.getString("created_by_name")), args.toArray());
    }

    @PostMapping("/api/projects/{projectId}/resource-bookings")
    @Transactional
    public Booking book(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @PathVariable Long projectId, @RequestBody BookingInput input) {
        if (user.getRole() == com.erp.backend.enums.Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vain luku -käyttäjä ei voi varata.");
        projects.findByIdAndTenantId(projectId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Työtä ei löydy."));
        if (input == null || input.resourceId() == null) throw bad("Valitse varattava kalusto.");
        Resource resource = resource(tenantId, input.resourceId());
        if (!resource.active()) throw bad(resource.name() + " ei ole käytössä.");
        if (input.startDate() == null || input.endDate() == null || input.endDate().isBefore(input.startDate())) throw bad("Tarkista varauksen päivät.");
        if (input.startDate().plusDays(366).isBefore(input.endDate())) throw bad("Varaus voi olla enintään vuoden.");
        List<Booking> clash = jdbc.query("""
            select b.*, p.code as project_code, p.name as project_name from resource_bookings b join projects p on p.id = b.project_id
            where b.tenant_id = ? and b.resource_id = ? and b.start_date <= ? and b.end_date >= ?""", (rs, i) -> new Booking(rs.getLong("id"),
            rs.getLong("resource_id"), resource.name(), resource.kind(), rs.getLong("project_id"), rs.getString("project_code"), rs.getString("project_name"),
            rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(), null, null),
            tenantId, resource.id(), Date.valueOf(input.endDate()), Date.valueOf(input.startDate()));
        if (!clash.isEmpty()) {
            Booking c = clash.get(0);
            throw new ResponseStatusException(HttpStatus.CONFLICT, resource.name() + " on jo varattu työlle " + c.projectCode() + " " + c.projectName()
                + " " + fi(c.startDate()) + "–" + fi(c.endDate()));
        }
        String note = input.note() == null || input.note().isBlank() ? null : input.note().strip();
        if (note != null && note.length() > 300) note = note.substring(0, 300);
        String by = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).strip();
        jdbc.update("insert into resource_bookings (tenant_id, resource_id, project_id, start_date, end_date, note, created_by_name, created_at) values (?, ?, ?, ?, ?, ?, ?, ?)",
            tenantId, resource.id(), projectId, Date.valueOf(input.startDate()), Date.valueOf(input.endDate()), note, by, Timestamp.from(Instant.now()));
        Long id = jdbc.queryForObject("select max(id) from resource_bookings where tenant_id = ?", Long.class, tenantId);
        return bookings(tenantId, projectId, null, null).stream().filter((b) -> b.id().equals(id)).findFirst().orElseThrow();
    }

    @DeleteMapping("/api/resources/bookings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @PathVariable Long id) {
        if (user.getRole() == com.erp.backend.enums.Role.READ_ONLY) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vain luku -käyttäjä ei voi perua varauksia.");
        int n = jdbc.update("delete from resource_bookings where id = ? and tenant_id = ?", id, tenantId);
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Varausta ei löydy.");
    }

    private Resource resource(Long tenantId, Long id) {
        return list(tenantId).stream().filter((r) -> r.id().equals(id)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kalustoa ei löydy."));
    }

    private static ResourceInput clean(ResourceInput input) {
        if (input == null || input.name() == null || input.name().isBlank()) throw bad("Anna nimi, esim. Henkilönostin tai Pakettiauto ABC-123.");
        String kind = input.kind() == null ? "EQUIPMENT" : input.kind();
        if (!KINDS.contains(kind)) throw bad("Laji on laite, ajoneuvo tai muu.");
        String name = input.name().strip();
        String identifier = input.identifier() == null || input.identifier().isBlank() ? null : input.identifier().strip();
        String notes = input.notes() == null || input.notes().isBlank() ? null : input.notes().strip();
        return new ResourceInput(name.length() > 120 ? name.substring(0, 120) : name, kind,
            identifier == null ? null : identifier.length() > 40 ? identifier.substring(0, 40) : identifier,
            notes == null ? null : notes.length() > 1000 ? notes.substring(0, 1000) : notes, input.active() == null || input.active());
    }

    private static String fi(LocalDate d) {
        return d.getDayOfMonth() + "." + d.getMonthValue() + ".";
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
