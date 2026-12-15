package com.erp.backend.onboarding;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.ai.AiFeature;
import com.erp.backend.ai.AiService;
import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.WorkType;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.erp.backend.services.AccountService;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.CompanyLookup;
import com.erp.backend.services.CustomerService;
import com.erp.backend.services.FinnishBusinessId;
import com.erp.backend.services.FinnishIban;
import com.erp.backend.services.MaterialService;
import com.erp.backend.services.WorkTypeService;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Ylläpito > Käyttöönotto: the platform admin fills a sold customer's Kenttä from what they know about
 * the company. Pasted information becomes an editable draft (AI, plus the business register); applying
 * the draft writes company details, work types, materials, customers and user invites into that company.
 * Applying is safe to repeat: existing work types, materials and customers are updated, not duplicated.
 */
@Service
public class CustomerSetup {

    public record Company(String name, String businessId, String streetAddress, String postalCode, String city, String email, String phone,
                          String iban, String bic, String website, Integer paymentTermDays) {
    }

    public record WorkTypeRow(String name, BigDecimal hourlyRate, BigDecimal costRate) {
    }

    public record MaterialRow(String name, String sku, String unit, BigDecimal salePrice, BigDecimal purchasePrice) {
    }

    public record CustomerRow(String name, String businessId, String type, String email, String phone, String address, String postalCode, String city) {
    }

    public record UserRow(String firstName, String lastName, String email, String role) {
    }

    public record Setup(Company company, String industry, boolean starterSet, List<WorkTypeRow> workTypes, List<MaterialRow> materials,
                        List<CustomerRow> customers, List<UserRow> users, String notes) {
    }

    public record Invite(String name, String email, String role, String link) {
    }

    public record Result(int workTypesAdded, int workTypesUpdated, int materialsAdded, int materialsUpdated, int customersAdded,
                         int customersSkipped, List<Invite> invites, List<String> warnings) {
    }

    private final TenantRepository tenants;
    private final WorkTypeService workTypeService;
    private final WorkTypeRepository workTypes;
    private final MaterialService materialService;
    private final MaterialRepository materials;
    private final CustomerService customerService;
    private final CustomerRepository customers;
    private final AccountService accounts;
    private final CompanyLookup lookup;
    private final AiService ai;
    private final AuditService audit;
    private final TenantAddresses addresses;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public CustomerSetup(TenantRepository tenants, WorkTypeService workTypeService, WorkTypeRepository workTypes, MaterialService materialService,
                         MaterialRepository materials, CustomerService customerService, CustomerRepository customers, AccountService accounts,
                         CompanyLookup lookup, AiService ai, AuditService audit, TenantAddresses addresses, PlatformTransactionManager transactions,
                         ObjectMapper json) {
        this.tenants = tenants;
        this.workTypeService = workTypeService;
        this.workTypes = workTypes;
        this.materialService = materialService;
        this.materials = materials;
        this.customerService = customerService;
        this.customers = customers;
        this.accounts = accounts;
        this.lookup = lookup;
        this.ai = ai;
        this.audit = audit;
        this.addresses = addresses;
        this.tx = new TransactionTemplate(transactions);
        this.json = json;
    }

    /** What the company already has, as a starting draft. */
    public Setup current(long tenantId) {
        Tenant t = tenant(tenantId);
        return new Setup(new Company(t.getName(), t.getBusinessId(), t.getStreetAddress(), t.getPostalCode(), t.getCity(), t.getEmail(), t.getPhone(),
            t.getIban(), t.getBic(), null, t.getPaymentTermDays()), null, false, List.of(), List.of(), List.of(), List.of(), null);
    }

    /** Pasted information → a draft to review. The business register fills the company's official name and address. */
    public Setup extract(String adminEmail, long tenantId, String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Liitä asiakkaan tiedot tekstinä.");
        if (text.length() > 60_000) throw new IllegalArgumentException("Teksti on liian pitkä (enintään 60 000 merkkiä).");
        tenant(tenantId);
        JsonNode d = ai.runForPlatform(adminEmail, AiFeature.CUSTOMER_SETUP, Map.of(), text).draft();
        JsonNode c = d.path("company");
        Company company = new Company(str(c, "name"), str(c, "businessId"), str(c, "streetAddress"), str(c, "postalCode"), str(c, "city"),
            str(c, "email"), str(c, "phone"), str(c, "iban"), str(c, "bic"), str(c, "website"), null);
        company = withRegister(company);
        List<WorkTypeRow> wt = new ArrayList<>();
        d.path("workTypes").forEach((n) -> wt.add(new WorkTypeRow(str(n, "name"), num(n, "hourlyRate"), num(n, "costRate"))));
        List<MaterialRow> mt = new ArrayList<>();
        d.path("materials").forEach((n) -> mt.add(new MaterialRow(str(n, "name"), str(n, "sku"), str(n, "unit"), num(n, "salePrice"), num(n, "purchasePrice"))));
        List<CustomerRow> cs = new ArrayList<>();
        d.path("customers").forEach((n) -> cs.add(new CustomerRow(str(n, "name"), str(n, "businessId"), str(n, "type"), str(n, "email"), str(n, "phone"),
            str(n, "address"), str(n, "postalCode"), str(n, "city"))));
        List<UserRow> us = new ArrayList<>();
        d.path("users").forEach((n) -> us.add(new UserRow(str(n, "firstName"), str(n, "lastName"), str(n, "email"), str(n, "role"))));
        String industry = str(d, "industry");
        return new Setup(company, "MUU".equals(industry) ? null : industry, wt.isEmpty() && industry != null && !"MUU".equals(industry),
            wt, mt, cs, us, str(d, "notes"));
    }

    /** Business register details for a Y-tunnus, for the "Hae Y-tunnuksella" button. */
    public Company register(String businessId) {
        if (businessId == null || !FinnishBusinessId.isValid(businessId.trim())) throw new IllegalArgumentException("Y-tunnus ei kelpaa.");
        return withRegister(new Company(null, businessId.trim(), null, null, null, null, null, null, null, null, null));
    }

    private Company withRegister(Company c) {
        if (c.businessId() == null || !FinnishBusinessId.isValid(c.businessId())) return c;
        try {
            return lookup.find(c.businessId()).map((r) -> new Company(r.name() != null ? r.name() : c.name(), c.businessId(),
                r.address() != null ? r.address() : c.streetAddress(), r.postalCode() != null ? r.postalCode() : c.postalCode(),
                r.city() != null ? r.city() : c.city(), c.email(), c.phone(), c.iban(), c.bic(),
                c.website() != null ? c.website() : r.website(), c.paymentTermDays())).orElse(c);
        } catch (RuntimeException e) {
            return c; // The register is unreachable: keep what was pasted.
        }
    }

    /** Writes the reviewed draft into the company, in one transaction. */
    public Result apply(String adminEmail, long tenantId, Setup setup) {
        if (setup == null) throw new IllegalArgumentException("Tiedot puuttuvat.");
        Result result = TenantScope.callAs(TenantScope.tenant(tenantId), () -> tx.execute((status) -> write(tenantId, setup)));
        audit.recordPlatform(tenantId, "platform.customer_setup", "Tenant", tenantId, adminEmail + ": " + result.workTypesAdded() + " työlajia, "
            + result.materialsAdded() + " tuotetta, " + result.customersAdded() + " asiakasta, " + result.invites().size() + " kutsua");
        return result;
    }

    private Result write(long tenantId, Setup s) {
        Tenant tenant = tenant(tenantId);
        if (tenant.isDemo()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Demoyritystä ei oteta käyttöön; luo oikea asiakas.");
        List<String> warnings = new ArrayList<>();
        if (s.company() != null) applyCompany(tenant, s.company(), warnings);

        List<WorkTypeRow> wtRows = new ArrayList<>(s.workTypes() == null ? List.of() : s.workTypes());
        List<MaterialRow> mRows = new ArrayList<>(s.materials() == null ? List.of() : s.materials());
        if (s.starterSet() && s.industry() != null) addStarterSet(s.industry(), wtRows, mRows, warnings);

        int wtAdded = 0, wtUpdated = 0;
        Map<String, WorkType> byName = new java.util.HashMap<>();
        for (WorkType w : workTypes.findByTenantId(tenantId)) byName.put(key(w.getName()), w);
        for (WorkTypeRow r : wtRows) {
            if (blank(r.name())) continue;
            BigDecimal rate = money(r.hourlyRate());
            BigDecimal cost = money(r.costRate());
            WorkType existing = byName.get(key(r.name()));
            if (r.name().strip().length() > 100) {
                warnings.add("Työlajin nimi on liian pitkä: " + cut(r.name(), 40) + "…");
                continue;
            }
            if (existing != null) {
                workTypeService.updateWorkType(tenantId, existing.getId(), existing.getName(), rate, cost, existing.isBillable(), existing.getDescription());
                wtUpdated++;
            } else {
                byName.put(key(r.name()), workTypeService.createWorkType(tenantId, r.name().strip(), null, rate, cost, true, null));
                wtAdded++;
            }
        }

        int mAdded = 0, mUpdated = 0;
        Map<String, Material> mByKey = new java.util.HashMap<>();
        for (Material m : materials.findByTenantId(tenantId)) {
            if (m.getSku() != null) mByKey.put("sku:" + key(m.getSku()), m);
            mByKey.put("name:" + key(m.getName()), m);
        }
        for (MaterialRow r : mRows) {
            if (blank(r.name())) continue;
            Material existing = !blank(r.sku()) ? mByKey.get("sku:" + key(r.sku())) : mByKey.get("name:" + key(r.name()));
            if (existing != null) {
                existing.setSalesPrice(money(r.salePrice()));
                if (r.purchasePrice() != null) existing.setPurchasePrice(money(r.purchasePrice()));
                materials.save(existing);
                mUpdated++;
            } else {
                Material m = materialService.createMaterial(tenantId, cut(r.name(), 200), blank(r.sku()) ? null : cut(r.sku(), 50), null,
                    money(r.purchasePrice()), money(r.salePrice()), null, BigDecimal.ZERO, null);
                if (m.getSku() != null) mByKey.put("sku:" + key(m.getSku()), m);
                mByKey.put("name:" + key(m.getName()), m);
                mAdded++;
            }
        }

        int cAdded = 0, cSkipped = 0;
        Set<String> known = new HashSet<>();
        for (Customer c : customers.findByTenantId(tenantId)) {
            known.add("name:" + key(c.getName()));
            if (c.getBusinessId() != null) known.add("id:" + key(c.getBusinessId()));
        }
        for (CustomerRow r : s.customers() == null ? List.<CustomerRow>of() : s.customers()) {
            if (blank(r.name())) continue;
            boolean exists = known.contains("name:" + key(r.name())) || (!blank(r.businessId()) && known.contains("id:" + key(r.businessId())));
            if (exists) { cSkipped++; continue; }
            String type = r.type() == null ? "COMPANY" : r.type().toUpperCase(Locale.ROOT);
            try {
                CustomerType.valueOf(type);
            } catch (IllegalArgumentException e) {
                type = "COMPANY";
            }
            String businessId = blank(r.businessId()) ? null : r.businessId().strip();
            if (businessId != null && !FinnishBusinessId.isValid(businessId)) {
                warnings.add(r.name() + ": Y-tunnus " + businessId + " ei kelpaa, jätettiin pois.");
                businessId = null;
            }
            String mail = blank(r.email()) ? null : r.email().strip();
            if (mail != null && !email(mail)) {
                warnings.add(r.name() + ": sähköposti " + mail + " ei kelpaa, jätettiin pois.");
                mail = null;
            }
            Customer c = customerService.createCustomer(tenantId, cut(r.name(), 200), mail == null ? null : cut(mail, 100), blank(r.city()) ? null : cut(r.city(), 100));
            customerService.updateCustomer(tenantId, c.getId(), c.getName(), c.getEmail(), blank(r.phone()) ? null : cut(r.phone(), 20), c.getCity(),
                blank(r.address()) ? null : cut(r.address(), 500), businessId, type);
            if (!blank(r.postalCode()) && r.postalCode().strip().matches("\\d{5}")) {
                customerService.setDetails(tenantId, c.getId(), new CustomerService.Details(r.postalCode().strip(), null, null, null, null, null, null, null, null, null));
            }
            known.add("name:" + key(r.name()));
            if (businessId != null) known.add("id:" + key(businessId));
            cAdded++;
        }

        List<Invite> invites = new ArrayList<>();
        for (UserRow u : s.users() == null ? List.<UserRow>of() : s.users()) {
            if (blank(u.email())) continue;
            if (!email(u.email())) {
                warnings.add((u.firstName() + " " + u.lastName()).strip() + ": sähköposti " + u.email() + " ei kelpaa, kutsua ei tehty.");
                continue;
            }
            Role role;
            try {
                role = u.role() == null ? Role.TECHNICIAN : Role.valueOf(u.role().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                role = Role.TECHNICIAN;
            }
            try {
                AccountService.CreatedInvite created = accounts.inviteForSetup(tenant, new AccountService.NewInvite(u.email(),
                    blank(u.firstName()) ? "?" : u.firstName(), blank(u.lastName()) ? "?" : u.lastName(), role));
                invites.add(new Invite((u.firstName() + " " + u.lastName()).strip(), created.invite().getEmail(), role.name(),
                    addresses.linkBase(tenant) + "/kutsu/?token=" + created.token()));
            } catch (RuntimeException e) {
                warnings.add(u.email() + ": " + e.getMessage());
            }
        }
        return new Result(wtAdded, wtUpdated, mAdded, mUpdated, cAdded, cSkipped, invites, warnings);
    }

    private void applyCompany(Tenant t, Company c, List<String> warnings) {
        if (!blank(c.name())) t.setName(c.name().strip());
        if (!blank(c.businessId())) {
            if (FinnishBusinessId.isValid(c.businessId().strip())) t.setBusinessId(c.businessId().strip());
            else warnings.add("Yrityksen Y-tunnus ei kelpaa, sitä ei vaihdettu.");
        }
        if (!blank(c.streetAddress())) t.setStreetAddress(cut(c.streetAddress(), 200));
        if (!blank(c.postalCode())) {
            if (c.postalCode().strip().matches("\\d{5}")) t.setPostalCode(c.postalCode().strip());
            else warnings.add("Postinumero " + c.postalCode() + " ei ole viisinumeroinen, sitä ei tallennettu.");
        }
        if (!blank(c.city())) t.setCity(cut(c.city(), 100));
        if (!blank(c.email())) {
            if (email(c.email())) t.setEmail(cut(c.email(), 200));
            else warnings.add("Sähköposti " + c.email() + " ei kelpaa, sitä ei tallennettu.");
        }
        if (!blank(c.phone())) t.setPhone(cut(c.phone(), 50));
        if (!blank(c.iban())) {
            if (FinnishIban.isValid(c.iban())) t.setIban(FinnishIban.compact(c.iban()));
            else warnings.add("Tilinumero " + c.iban() + " ei ole kelvollinen suomalainen IBAN, sitä ei tallennettu.");
        }
        if (!blank(c.bic())) {
            String bic = c.bic().strip().toUpperCase(Locale.ROOT);
            if (bic.matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?")) t.setBic(bic);
            else warnings.add("BIC " + c.bic() + " ei kelpaa, sitä ei tallennettu.");
        }
        if (c.paymentTermDays() != null && c.paymentTermDays() >= 0 && c.paymentTermDays() <= 90) t.setPaymentTermDays(c.paymentTermDays());
        tenants.save(t);
    }

    /** The industry's typical work types and materials (from the demo templates), for prices to adjust later. */
    private void addStarterSet(String industry, List<WorkTypeRow> wt, List<MaterialRow> mt, List<String> warnings) {
        String file = switch (industry) {
            case "LVI" -> "lvi";
            case "SAHKO" -> "sahko";
            case "RAKENNUS" -> "rakennus";
            case "KIINTEISTO" -> "kiinteisto";
            default -> null;
        };
        if (file == null) return;
        try (InputStream in = getClass().getResourceAsStream("/demo-templates/" + file + ".json")) {
            JsonNode t = json.readTree(in);
            Set<String> have = new HashSet<>();
            wt.forEach((r) -> have.add(key(r.name())));
            t.path("workTypes").forEach((n) -> {
                if (!have.contains(key(n.path("name").asText()))) wt.add(new WorkTypeRow(n.path("name").asText(), n.path("hourlyRate").decimalValue(), n.path("costRate").decimalValue()));
            });
            t.path("materials").forEach((n) -> mt.add(new MaterialRow(n.path("name").asText(), n.path("sku").asText(null), null,
                n.path("salesPrice").decimalValue(), n.path("purchasePrice").decimalValue())));
        } catch (Exception e) {
            warnings.add("Toimialan aloituspakettia ei voitu lukea.");
        }
    }

    private Tenant tenant(long id) {
        return TenantScope.asSystem(() -> tenants.findById(id)).orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
    }

    private static String str(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() || v.asText().isBlank() ? null : v.asText().strip();
    }

    private static BigDecimal num(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNumber() ? v.decimalValue() : null;
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v.max(BigDecimal.ZERO)).setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean email(String s) {
        return s != null && s.strip().length() <= 200 && s.strip().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    }

    private static String cut(String s, int max) {
        String v = s.strip();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String key(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
