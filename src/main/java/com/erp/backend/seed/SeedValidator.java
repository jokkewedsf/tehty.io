package com.erp.backend.seed;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.erp.backend.services.FinnishBusinessId;

/**
 * Checks a {@link TenantSeed} before anything is written: required fields, allowed values, sizes and
 * that every reference (customer, person, job keys; work type codes; material SKUs) exists. Collects
 * every problem with its path, e.g. {@code jobs[2].hours[0].person: unknown person "x"}.
 */
public final class SeedValidator {

    static final int MAX_ITEMS = 300;
    private static final Pattern TIME = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");
    private static final Pattern KEY = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,39}$");
    private static final Set<String> INDUSTRIES = Set.of("LVI", "SAHKO", "RAKENNUS", "KIINTEISTO");

    private final List<String> problems = new ArrayList<>();

    private SeedValidator() {
    }

    /** All problems found; empty when the seed can be imported. */
    public static List<String> problems(TenantSeed seed) {
        SeedValidator validator = new SeedValidator();
        validator.check(seed);
        return validator.problems;
    }

    /** Throws IllegalArgumentException listing the problems, if there are any. */
    public static void requireValid(TenantSeed seed) {
        List<String> found = problems(seed);
        if (!found.isEmpty()) {
            throw new IllegalArgumentException("Aineisto ei kelpaa: " + String.join("; ", found.subList(0, Math.min(found.size(), 20)))
                + (found.size() > 20 ? " (ja " + (found.size() - 20) + " muuta)" : ""));
        }
    }

    private void check(TenantSeed seed) {
        if (seed == null) {
            problems.add("aineisto puuttuu");
            return;
        }
        if (!TenantSeed.SCHEMA.equals(seed.schema())) problems.add("schema: oltava " + TenantSeed.SCHEMA);
        TenantSeed.Company company = seed.company();
        if (company == null) {
            problems.add("company: puuttuu");
        } else {
            text("company.name", company.name(), 2, 200);
            if (company.businessId() != null && !FinnishBusinessId.isValid(company.businessId())) problems.add("company.businessId: virheellinen Y-tunnus");
            oneOf("company.industry", company.industry(), INDUSTRIES, false);
            optionalText("company.city", company.city(), 100);
            if (company.logoDataUrl() != null && (!company.logoDataUrl().startsWith("data:image/") || company.logoDataUrl().length() > 300_000)) {
                problems.add("company.logoDataUrl: oltava kuva (data:image/...), enintään 300 kt");
            }
        }

        Set<String> workTypes = keys("workTypes", seed.workTypes(), TenantSeed.WorkType::code, false);
        each("workTypes", seed.workTypes(), (path, workType) -> {
            text(path + ".name", workType.name(), 2, 100);
            amount(path + ".hourlyRate", workType.hourlyRate(), true);
            amount(path + ".costRate", workType.costRate(), true);
        });
        Set<String> skus = keys("materials", seed.materials(), TenantSeed.Material::sku, false);
        each("materials", seed.materials(), (path, material) -> {
            text(path + ".name", material.name(), 2, 200);
            amount(path + ".purchasePrice", material.purchasePrice(), true);
            amount(path + ".salesPrice", material.salesPrice(), true);
        });
        Set<String> people = keys("people", seed.people(), TenantSeed.Person::key, true);
        // "owner" is the company's owner, created before the seed is imported.
        people.add("owner");
        each("people", seed.people(), (path, person) -> {
            text(path + ".firstName", person.firstName(), 1, 100);
            text(path + ".lastName", person.lastName(), 1, 100);
            oneOf(path + ".role", person.role(), Set.of("TECHNICIAN", "OFFICE"), false);
        });
        Set<String> customers = keys("customers", seed.customers(), TenantSeed.Customer::key, true);
        each("customers", seed.customers(), (path, customer) -> {
            text(path + ".name", customer.name(), 2, 200);
            oneOf(path + ".type", customer.type(), Set.of("COMPANY", "PRIVATE"), false);
            if (customer.businessId() != null && !FinnishBusinessId.isValid(customer.businessId())) problems.add(path + ".businessId: virheellinen Y-tunnus");
        });

        Set<String> jobs = keys("jobs", seed.jobs(), TenantSeed.Job::key, true);
        each("jobs", seed.jobs(), (path, job) -> {
            reference(path + ".customer", job.customer(), customers, "asiakas");
            text(path + ".name", job.name(), 2, 200);
            oneOf(path + ".status", job.status(), Set.of("PLANNING", "ACTIVE", "ON_HOLD", "COMPLETED"), false);
            oneOf(path + ".billingMode", job.billingMode(), Set.of("TIME_AND_MATERIAL", "FIXED_PRICE"), true);
            range(path + ".progress", job.progress(), 0, 100);
            range(path + ".workSharePercent", job.workSharePercent(), 0, 100);
            if (job.visit() != null) {
                reference(path + ".visit.technician", job.visit().technician(), people, "henkilö");
                time(path + ".visit.start", job.visit().start());
                time(path + ".visit.end", job.visit().end());
                oneOf(path + ".visit.status", job.visit().status(), Set.of("SCHEDULED", "EN_ROUTE", "ON_SITE", "DONE"), true);
            }
            each(path + ".checklist", job.checklist(), (p, item) -> text(p + ".label", item.label(), 1, 200));
            each(path + ".photos", job.photos(), (p, photo) -> {
                oneOf(p + ".kind", photo.kind(), Set.of("BEFORE", "AFTER", "DETAIL"), false);
                text(p + ".caption", photo.caption(), 1, 80);
            });
            each(path + ".budgetLines", job.budgetLines(), (p, line) -> {
                text(p + ".code", line.code(), 1, 20);
                text(p + ".name", line.name(), 1, 200);
                oneOf(p + ".costType", line.costType(), Set.of("LABOUR", "MATERIAL", "SUBCONTRACT", "EQUIPMENT", "OTHER"), false);
                amount(p + ".amount", line.amount(), true);
            });
            each(path + ".hours", job.hours(), (p, hours) -> {
                reference(p + ".person", hours.person(), people, "henkilö");
                reference(p + ".workType", hours.workType(), workTypes, "työlaji");
                time(p + ".start", hours.start());
                time(p + ".end", hours.end());
                if (hours.start() != null && hours.end() != null && hours.start().compareTo(hours.end()) >= 0) problems.add(p + ": loppu ennen alkua");
            });
            each(path + ".materials", job.materials(), (p, use) -> materialUse(p, use, skus));
            if (job.instalments() != null && !"FIXED_PRICE".equals(job.billingMode())) problems.add(path + ".instalments: vain urakalla (FIXED_PRICE)");
            each(path + ".instalments", job.instalments(), (p, instalment) -> {
                text(p + ".name", instalment.name(), 1, 200);
                amount(p + ".amount", instalment.amount(), true);
            });
            each(path + ".extraWorks", job.extraWorks(), (p, work) -> {
                text(p + ".title", work.title(), 1, 200);
                oneOf(p + ".status", work.status(), Set.of("PENDING", "APPROVED", "REJECTED"), false);
                if (!"PENDING".equals(work.status()) && work.amount() == null) problems.add(p + ".amount: hinta tarvitaan päätökseen");
            });
            if (job.invoice() != null) oneOf(path + ".invoice.status", job.invoice().status(), Set.of("SENT", "PAID", "OVERDUE"), false);
        });

        each("quotes", seed.quotes(), (path, quote) -> {
            reference(path + ".customer", quote.customer(), customers, "asiakas");
            text(path + ".title", quote.title(), 2, 200);
            reference(path + ".workType", quote.workType(), workTypes, "työlaji");
            amount(path + ".laborHours", quote.laborHours(), false);
            oneOf(path + ".status", quote.status(), Set.of("DRAFT", "SENT", "ACCEPTED", "REJECTED"), false);
            each(path + ".lines", quote.lines(), (p, use) -> materialUse(p, use, skus));
        });
        each("tasks", seed.tasks(), (path, task) -> {
            if (task.job() != null) reference(path + ".job", task.job(), jobs, "työ");
            if (task.assignee() != null) reference(path + ".assignee", task.assignee(), people, "henkilö");
            text(path + ".title", task.title(), 2, 200);
            oneOf(path + ".priority", task.priority(), Set.of("LOW", "NORMAL", "HIGH", "URGENT"), false);
            oneOf(path + ".status", task.status(), Set.of("NOT_STARTED", "IN_PROGRESS", "WAITING", "COMPLETED"), false);
        });
    }

    private interface Check<T> {
        void accept(String path, T item);
    }

    private <T> void each(String path, List<T> items, Check<T> check) {
        if (items == null) return;
        if (items.size() > MAX_ITEMS) {
            problems.add(path + ": enintään " + MAX_ITEMS + " riviä");
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == null) problems.add(path + "[" + i + "]: tyhjä");
            else check.accept(path + "[" + i + "]", items.get(i));
        }
    }

    private <T> Set<String> keys(String path, List<T> items, Function<T, String> key, boolean strictFormat) {
        Set<String> seen = new HashSet<>();
        if (items == null) return seen;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == null) continue;
            String value = key.apply(items.get(i));
            String itemPath = path + "[" + i + "]";
            if (value == null || value.isBlank()) problems.add(itemPath + ": tunniste puuttuu");
            else if (strictFormat && !KEY.matcher(value).matches()) problems.add(itemPath + ": tunnisteessa vain a–z, 0–9, - ja _");
            else if (value.length() > 50) problems.add(itemPath + ": tunniste on liian pitkä");
            else if (!seen.add(value)) problems.add(itemPath + ": tunniste \"" + value + "\" on jo käytössä");
        }
        return seen;
    }

    private void materialUse(String path, TenantSeed.MaterialUse use, Set<String> skus) {
        reference(path + ".sku", use.sku(), skus, "materiaali");
        if (use.quantity() == null || use.quantity().signum() <= 0) problems.add(path + ".quantity: oltava yli 0");
    }

    private void reference(String path, String value, Set<String> known, String what) {
        if (value == null || value.isBlank()) problems.add(path + ": puuttuu");
        else if (!known.contains(value)) problems.add(path + ": tuntematon " + what + " \"" + value + "\"");
    }

    private void text(String path, String value, int min, int max) {
        if (value == null || value.trim().length() < min) problems.add(path + ": puuttuu");
        else if (value.length() > max) problems.add(path + ": enintään " + max + " merkkiä");
    }

    private void optionalText(String path, String value, int max) {
        if (value != null && value.length() > max) problems.add(path + ": enintään " + max + " merkkiä");
    }

    private void oneOf(String path, String value, Set<String> allowed, boolean optional) {
        if (value == null) {
            if (!optional) problems.add(path + ": puuttuu");
        } else if (!allowed.contains(value)) {
            problems.add(path + ": sallittuja ovat " + String.join(", ", allowed.stream().sorted().toList()));
        }
    }

    private void amount(String path, BigDecimal value, boolean required) {
        if (value == null) {
            if (required) problems.add(path + ": puuttuu");
        } else if (value.signum() < 0 || value.compareTo(new BigDecimal("10000000")) > 0) {
            problems.add(path + ": oltava 0–10 000 000");
        }
    }

    private void range(String path, Integer value, int min, int max) {
        if (value != null && (value < min || value > max)) problems.add(path + ": oltava " + min + "–" + max);
    }

    private void time(String path, String value) {
        if (value == null || !TIME.matcher(value).matches()) problems.add(path + ": aika muodossa HH:mm");
    }
}
