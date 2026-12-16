package com.erp.backend.stock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.entities.Material;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.MaterialRepository;

/**
 * Varasto (as in Finago Ecom's varastonhallinta): stock locations such as the warehouse and each van,
 * stock per location, and a log of every movement (in, out to a job, moved, counted). A material's
 * stock quantity stays the company-wide total; what is not on any location counts as "Sijoittamaton".
 */
@Service
public class Stock {

    public record Location(Long id, String name, boolean active) {
    }

    public record Place(Long locationId, String locationName, BigDecimal quantity) {
    }

    public record Item(Long materialId, String name, String sku, String category, BigDecimal total, BigDecimal reorderPoint,
                       BigDecimal unlocated, List<Place> places, boolean low) {
    }

    public record Movement(Long id, Long materialId, String materialName, Long locationId, String locationName, BigDecimal quantity, String kind,
                           Long projectId, String projectCode, String note, String createdByName, Instant createdAt) {
    }

    public record CountLine(Long materialId, BigDecimal quantity) {
    }

    private final JdbcTemplate jdbc;
    private final MaterialRepository materials;

    public Stock(JdbcTemplate jdbc, MaterialRepository materials) {
        this.jdbc = jdbc;
        this.materials = materials;
    }

    // ---- locations ----

    public List<Location> locations(Long tenantId) {
        return jdbc.query("select * from stock_locations where tenant_id = ? order by active desc, name", (rs, i) -> new Location(rs.getLong("id"),
            rs.getString("name"), rs.getBoolean("active")), tenantId);
    }

    @Transactional
    public Location saveLocation(Long tenantId, Long id, String name, Boolean active) {
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) throw bad("Anna varastopaikalle nimi, esim. Päävarasto tai Pakettiauto KTA-412.");
        if (n.length() > 80) n = n.substring(0, 80);
        if (id == null) {
            jdbc.update("insert into stock_locations (tenant_id, name, active, created_at) values (?, ?, ?, ?)", tenantId, n, active == null || active,
                Timestamp.from(Instant.now()));
            id = jdbc.queryForObject("select max(id) from stock_locations where tenant_id = ?", Long.class, tenantId);
        } else {
            location(tenantId, id);
            jdbc.update("update stock_locations set name = ?, active = ? where id = ? and tenant_id = ?", n, active == null || active, id, tenantId);
        }
        return location(tenantId, id);
    }

    @Transactional
    public void deleteLocation(Long tenantId, Long id) {
        location(tenantId, id);
        BigDecimal held = jdbc.queryForObject("select coalesce(sum(quantity), 0) from material_stock where location_id = ? and tenant_id = ?", BigDecimal.class, id, tenantId);
        if (held != null && held.signum() != 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Varastopaikassa on vielä tavaraa. Siirrä tai inventoi se ensin.");
        jdbc.update("delete from stock_locations where id = ? and tenant_id = ?", id, tenantId);
    }

    // ---- stock ----

    public List<Item> items(Long tenantId) {
        Map<Long, List<Place>> places = new HashMap<>();
        jdbc.query("""
            select s.material_id, s.location_id, l.name, s.quantity from material_stock s join stock_locations l on l.id = s.location_id
            where s.tenant_id = ? and s.quantity <> 0 order by l.name""", (rs) -> {
            places.computeIfAbsent(rs.getLong("material_id"), (k) -> new ArrayList<>())
                .add(new Place(rs.getLong("location_id"), rs.getString("name"), rs.getBigDecimal("quantity")));
        }, tenantId);
        List<Item> out = new ArrayList<>();
        for (Material m : materials.findByTenantId(tenantId)) {
            BigDecimal total = m.getStockQuantity() == null ? BigDecimal.ZERO : m.getStockQuantity();
            List<Place> own = places.getOrDefault(m.getId(), List.of());
            BigDecimal located = own.stream().map(Place::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            boolean low = m.getReorderPoint() != null && m.getReorderPoint().signum() > 0 && total.compareTo(m.getReorderPoint()) <= 0;
            out.add(new Item(m.getId(), m.getName(), m.getSku(), m.getCategory(), scale(total), m.getReorderPoint(), scale(total.subtract(located)), own, low));
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    /** Vastaanotto: goods in (from a supplier or a purchase invoice) to a location or to the company stock. */
    @Transactional
    public Item receive(User user, Long tenantId, Long materialId, Long locationId, BigDecimal quantity, String note) {
        BigDecimal qty = positive(quantity);
        Material m = material(tenantId, materialId);
        if (locationId != null) addAt(tenantId, materialId, location(tenantId, locationId).id(), qty);
        m.setStockQuantity(total(m).add(qty));
        materials.save(m);
        log(tenantId, user, materialId, locationId, qty, "IN", null, note);
        return item(tenantId, materialId);
    }

    /** Siirto: from one location to another (filling a van); the total stays. */
    @Transactional
    public Item move(User user, Long tenantId, Long materialId, Long fromId, Long toId, BigDecimal quantity, String note) {
        BigDecimal qty = positive(quantity);
        material(tenantId, materialId);
        if (toId == null) throw bad("Valitse, mihin siirretään.");
        if (toId.equals(fromId)) throw bad("Valitse eri varastopaikka.");
        location(tenantId, toId);
        if (fromId != null) {
            location(tenantId, fromId);
            BigDecimal there = at(tenantId, materialId, fromId);
            if (there.compareTo(qty) < 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Lähtöpaikassa on vain " + plain(there) + ".");
            addAt(tenantId, materialId, fromId, qty.negate());
        } else {
            BigDecimal free = item(tenantId, materialId).unlocated();
            if (free.compareTo(qty) < 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Sijoittamatonta saldoa on vain " + plain(free) + ".");
        }
        addAt(tenantId, materialId, toId, qty);
        log(tenantId, user, materialId, fromId, qty.negate(), "MOVE", null, note);
        log(tenantId, user, materialId, toId, qty, "MOVE", null, note);
        return item(tenantId, materialId);
    }

    /** Inventaario: the counted quantities replace what the system had; the difference is logged. */
    @Transactional
    public List<Item> count(User user, Long tenantId, Long locationId, List<CountLine> lines, String note) {
        if (lines == null || lines.isEmpty()) throw bad("Anna laskettu määrä ainakin yhdelle materiaalille.");
        if (locationId != null) location(tenantId, locationId);
        List<Item> out = new ArrayList<>();
        for (CountLine line : lines) {
            if (line.quantity() == null || line.quantity().signum() < 0) throw bad("Laskettu määrä ei voi olla negatiivinen.");
            Material m = material(tenantId, line.materialId());
            BigDecimal before = locationId != null ? at(tenantId, m.getId(), locationId) : item(tenantId, m.getId()).unlocated();
            BigDecimal delta = line.quantity().subtract(before);
            if (delta.signum() == 0) continue;
            if (locationId != null) addAt(tenantId, m.getId(), locationId, delta);
            m.setStockQuantity(total(m).add(delta));
            materials.save(m);
            log(tenantId, user, m.getId(), locationId, delta, "COUNT", null, note);
            out.add(item(tenantId, m.getId()));
        }
        return out;
    }

    /** Called when material is booked to a job: the total already went down; this takes it from a place and logs it. */
    public void usedOnJob(User user, Long tenantId, Long materialId, Long locationId, BigDecimal quantity, Long projectId) {
        if (locationId != null) {
            location(tenantId, locationId);
            addAt(tenantId, materialId, locationId, quantity.negate());
        }
        log(tenantId, user, materialId, locationId, quantity.negate(), "OUT", projectId, null);
    }

    public List<Movement> movements(Long tenantId, Long materialId, int limit) {
        String sql = """
            select m.*, mat.name as material_name, l.name as location_name, p.code as project_code from stock_movements m
            join materials mat on mat.id = m.material_id left join stock_locations l on l.id = m.location_id left join projects p on p.id = m.project_id
            where m.tenant_id = ?""" + (materialId == null ? "" : " and m.material_id = ?") + " order by m.created_at desc, m.id desc";
        Object[] args = materialId == null ? new Object[] {tenantId} : new Object[] {tenantId, materialId};
        List<Movement> all = jdbc.query(sql, (rs, i) -> new Movement(rs.getLong("id"), rs.getLong("material_id"), rs.getString("material_name"),
            (Long) rs.getObject("location_id", Long.class), rs.getString("location_name"), rs.getBigDecimal("quantity"), rs.getString("kind"),
            (Long) rs.getObject("project_id", Long.class), rs.getString("project_code"), rs.getString("note"), rs.getString("created_by_name"),
            rs.getTimestamp("created_at").toInstant()), args);
        return all.size() > limit ? all.subList(0, limit) : all;
    }

    // ---- helpers ----

    private Item item(Long tenantId, Long materialId) {
        return items(tenantId).stream().filter((i) -> i.materialId().equals(materialId)).findFirst().orElseThrow();
    }

    private Location location(Long tenantId, Long id) {
        return locations(tenantId).stream().filter((l) -> l.id().equals(id)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Varastopaikkaa ei löydy."));
    }

    private Material material(Long tenantId, Long id) {
        if (id == null) throw bad("Valitse materiaali.");
        return materials.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Materiaalia ei löydy."));
    }

    private BigDecimal at(Long tenantId, Long materialId, Long locationId) {
        List<BigDecimal> q = jdbc.queryForList("select quantity from material_stock where tenant_id = ? and material_id = ? and location_id = ?",
            BigDecimal.class, tenantId, materialId, locationId);
        return q.isEmpty() ? BigDecimal.ZERO : q.get(0);
    }

    private void addAt(Long tenantId, Long materialId, Long locationId, BigDecimal delta) {
        int n = jdbc.update("update material_stock set quantity = quantity + ? where tenant_id = ? and material_id = ? and location_id = ?",
            delta, tenantId, materialId, locationId);
        if (n == 0) jdbc.update("insert into material_stock (tenant_id, material_id, location_id, quantity) values (?, ?, ?, ?)", tenantId, materialId, locationId, delta);
    }

    private void log(Long tenantId, User user, Long materialId, Long locationId, BigDecimal quantity, String kind, Long projectId, String note) {
        String by = user == null ? null : ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).strip();
        String n = note == null || note.isBlank() ? null : note.strip().length() > 300 ? note.strip().substring(0, 300) : note.strip();
        jdbc.update("insert into stock_movements (tenant_id, material_id, location_id, quantity, kind, project_id, note, created_by_name, created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            tenantId, materialId, locationId, quantity, kind, projectId, n, by, Timestamp.from(Instant.now()));
    }

    private static BigDecimal total(Material m) {
        return m.getStockQuantity() == null ? BigDecimal.ZERO : m.getStockQuantity();
    }

    private static BigDecimal positive(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) throw bad("Määrän on oltava yli 0.");
        if (quantity.compareTo(new BigDecimal("1000000")) > 0) throw bad("Määrä on liian suuri.");
        return quantity.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
