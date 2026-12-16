package com.erp.backend.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Material;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.MaterialRepository;

/**
 * Hinnoittelusäännöt (as Finago Ecom's "tuotehinnoittelu ja alennukset"): a customer's discount on all
 * materials, on a product group, or an agreed price or discount on one material. The most specific
 * rule wins (material, then group, then all); without a rule the material's own sales price is used.
 * Prices apply when material goes on the customer's job, order or quote.
 */
@Service
@RestController
public class PriceRules {

    public record Rule(Long id, Long customerId, String category, Long materialId, String materialName, BigDecimal discountPercent,
                       BigDecimal fixedPrice, String note) {
    }

    public record RuleInput(String category, Long materialId, BigDecimal discountPercent, BigDecimal fixedPrice, String note) {
    }

    public record Quote(Long materialId, String name, BigDecimal listPrice, BigDecimal price, String rule) {
    }

    private final JdbcTemplate jdbc;
    private final CustomerRepository customers;
    private final MaterialRepository materials;

    public PriceRules(JdbcTemplate jdbc, CustomerRepository customers, MaterialRepository materials) {
        this.jdbc = jdbc;
        this.customers = customers;
        this.materials = materials;
    }

    @GetMapping("/api/customers/{customerId}/price-rules")
    @PreAuthorize("hasRole('OFFICE')")
    public List<Rule> rules(@CompanyId Long tenantId, @PathVariable Long customerId) {
        return jdbc.query("""
            select r.*, m.name as material_name from price_rules r left join materials m on m.id = r.material_id
            where r.tenant_id = ? and r.customer_id = ? order by r.material_id nulls first, r.category nulls first, r.id""",
            (rs, i) -> new Rule(rs.getLong("id"), rs.getLong("customer_id"), rs.getString("category"), (Long) rs.getObject("material_id", Long.class),
                rs.getString("material_name"), rs.getBigDecimal("discount_percent"), rs.getBigDecimal("fixed_price"), rs.getString("note")), tenantId, customerId);
    }

    @PostMapping("/api/customers/{customerId}/price-rules")
    @PreAuthorize("hasRole('OFFICE')")
    public Rule add(@CompanyId Long tenantId, @PathVariable Long customerId, @RequestBody RuleInput input) {
        customers.findByIdAndTenantId(customerId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy."));
        if (input == null) throw bad("Säännön tiedot puuttuvat.");
        String category = input.category() == null || input.category().isBlank() ? null : input.category().strip();
        Long materialId = input.materialId();
        if (materialId != null) {
            materials.findByIdAndTenantId(materialId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Materiaalia ei löydy."));
            category = null;
        }
        boolean discount = input.discountPercent() != null;
        boolean fixed = input.fixedPrice() != null;
        if (discount == fixed) throw bad("Anna joko alennusprosentti tai sovittu hinta.");
        if (fixed && materialId == null) throw bad("Sovittu hinta annetaan yhdelle materiaalille.");
        if (discount && (input.discountPercent().signum() < 0 || input.discountPercent().compareTo(BigDecimal.valueOf(100)) > 0)) throw bad("Alennus 0–100 %.");
        if (fixed && input.fixedPrice().signum() < 0) throw bad("Hinta ei voi olla negatiivinen.");
        String note = input.note() == null || input.note().isBlank() ? null : input.note().strip();
        if (note != null && note.length() > 200) note = note.substring(0, 200);
        // One rule per target: a new one replaces the old.
        jdbc.update("delete from price_rules where tenant_id = ? and customer_id = ? and coalesce(category, '') = ? and coalesce(material_id, 0) = ?",
            tenantId, customerId, category == null ? "" : category, materialId == null ? 0L : materialId);
        jdbc.update("insert into price_rules (tenant_id, customer_id, category, material_id, discount_percent, fixed_price, note, created_at) values (?, ?, ?, ?, ?, ?, ?, ?)",
            tenantId, customerId, category, materialId, discount ? input.discountPercent() : null, fixed ? input.fixedPrice() : null, note, Timestamp.from(Instant.now()));
        Long id = jdbc.queryForObject("select max(id) from price_rules where tenant_id = ? and customer_id = ?", Long.class, tenantId, customerId);
        return rules(tenantId, customerId).stream().filter((r) -> r.id().equals(id)).findFirst().orElseThrow();
    }

    @DeleteMapping("/api/customers/{customerId}/price-rules/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@CompanyId Long tenantId, @PathVariable Long customerId, @PathVariable Long id) {
        int n = jdbc.update("delete from price_rules where id = ? and customer_id = ? and tenant_id = ?", id, customerId, tenantId);
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sääntöä ei löydy.");
    }

    /** What the customer pays for each material (Asiakkaan hinnasto). */
    @GetMapping("/api/customers/{customerId}/prices")
    @PreAuthorize("hasRole('TECHNICIAN')")
    public List<Quote> prices(@CompanyId Long tenantId, @PathVariable Long customerId, @RequestParam(required = false) Long materialId) {
        Customer customer = customers.findByIdAndTenantId(customerId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asiakasta ei löydy."));
        List<Rule> rules = rules(tenantId, customer.getId());
        return materials.findByTenantId(tenantId).stream().filter((m) -> materialId == null || m.getId().equals(materialId))
            .map((m) -> quote(m, rules)).sorted(Comparator.comparing(Quote::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** The unit price for a customer's job; the material's own price when there is no customer or rule. Called inside the app, so not access-checked. */
    public BigDecimal priceFor(Long tenantId, Customer customer, Material material) {
        if (customer == null) return material.getSalesPrice();
        return quote(material, rules(tenantId, customer.getId())).price();
    }

    private static Quote quote(Material m, List<Rule> rules) {
        BigDecimal list = m.getSalesPrice() == null ? BigDecimal.ZERO : m.getSalesPrice();
        Rule rule = rules.stream().filter((r) -> m.getId().equals(r.materialId())).findFirst()
            .or(() -> rules.stream().filter((r) -> r.materialId() == null && r.category() != null && r.category().equalsIgnoreCase(m.getCategory() == null ? "" : m.getCategory())).findFirst())
            .or(() -> rules.stream().filter((r) -> r.materialId() == null && r.category() == null).findFirst())
            .orElse(null);
        if (rule == null) return new Quote(m.getId(), m.getName(), list, list, null);
        BigDecimal price = rule.fixedPrice() != null ? rule.fixedPrice()
            : list.multiply(BigDecimal.ONE.subtract(rule.discountPercent().movePointLeft(2))).setScale(2, RoundingMode.HALF_UP);
        String label = rule.fixedPrice() != null ? "Sovittu hinta"
            : "-" + rule.discountPercent().stripTrailingZeros().toPlainString().replace('.', ',') + " %"
                + (rule.materialId() != null ? "" : rule.category() != null ? " (" + rule.category() + ")" : " (kaikki)");
        return new Quote(m.getId(), m.getName(), list, price, label);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
