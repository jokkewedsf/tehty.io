package com.erp.backend.demo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import com.erp.backend.seed.TenantSeed;

/**
 * Applies a prospect's company information on top of an industry template: name, business ID, logo,
 * town, their services as work types, their own example customers and their price level. The result
 * is still a tenant-seed.v1, validated and imported like any other.
 */
public final class DemoPersonalizer {

    private DemoPersonalizer() {
    }

    /** priceLevel: LOW (−10 %), NORMAL or HIGH (+15 %). */
    public record CompanyInfo(String companyName, String businessId, String logoDataUrl, String city, List<String> services,
                       List<String> sampleCustomers, String priceLevel) {
    }

    static TenantSeed apply(TenantSeed template, CompanyInfo info) {
        if (info == null) return template;
        BigDecimal factor = switch (info.priceLevel() == null ? "NORMAL" : info.priceLevel()) {
            case "LOW" -> new BigDecimal("0.90");
            case "HIGH" -> new BigDecimal("1.15");
            default -> BigDecimal.ONE;
        };
        String templateCity = template.company().city();
        String city = blank(info.city()) ? templateCity : info.city().trim();
        Function<String, String> place = address -> address == null || city.equals(templateCity) ? address
            : address.replaceAll("\\d{5} " + java.util.regex.Pattern.quote(templateCity), city).replace(templateCity, city);

        TenantSeed.Company c = template.company();
        TenantSeed.Company company = new TenantSeed.Company(
            blank(info.companyName()) ? c.name() : info.companyName().trim(),
            blank(info.businessId()) ? c.businessId() : info.businessId().trim(),
            c.industry(), c.streetAddress(), city.equals(templateCity) ? c.postalCode() : null, city, c.email(), c.phone(), c.iban(),
            c.paymentTermDays(), blank(info.logoDataUrl()) ? c.logoDataUrl() : info.logoDataUrl());

        List<String> services = clean(info.services());
        List<TenantSeed.WorkType> workTypes = new ArrayList<>();
        for (int i = 0; i < template.workTypes().size(); i++) {
            TenantSeed.WorkType type = template.workTypes().get(i);
            workTypes.add(new TenantSeed.WorkType(type.code(), i < services.size() ? services.get(i) : type.name(),
                scale(type.hourlyRate(), factor), type.costRate()));
        }
        List<TenantSeed.Material> materials = template.materials().stream().map(m -> new TenantSeed.Material(
            m.sku(), m.name(), m.category(), m.supplier(), m.purchasePrice(), scale(m.salesPrice(), factor), m.stock())).toList();

        List<String> names = clean(info.sampleCustomers());
        List<TenantSeed.Customer> customers = new ArrayList<>();
        for (int i = 0; i < template.customers().size(); i++) {
            TenantSeed.Customer t = template.customers().get(i);
            boolean renamed = i < names.size();
            String name = renamed ? names.get(i) : t.name();
            String type = renamed ? (looksLikeCompany(name) ? "COMPANY" : "PRIVATE") : t.type();
            customers.add(new TenantSeed.Customer(t.key(), name, type, renamed ? null : t.businessId(), t.email(), t.phone(),
                place.apply(t.address()), city.equals(templateCity) ? t.city() : city));
        }

        List<TenantSeed.Job> jobs = template.jobs().stream().map(j -> new TenantSeed.Job(j.key(), j.customer(), j.name(),
            place.apply(j.siteAddress()), j.description(), j.status(), j.startDay(), j.endDay(), j.progress(), scale(j.budget(), factor),
            j.billingMode(), j.workSharePercent(), j.visit(), j.checklist(), j.photos(), j.budgetLines(), j.hours(), j.materials(),
            j.instalments() == null ? null : j.instalments().stream().map(x -> new TenantSeed.Instalment(x.name(), scale(x.amount(), factor), x.day(), x.invoiced())).toList(),
            j.extraWorks() == null ? null : j.extraWorks().stream().map(x -> new TenantSeed.ExtraWork(x.title(), x.description(), scale(x.amount(), factor), x.status(), x.decidedBy())).toList(),
            j.invoice(), j.fieldNotes())).toList();

        return new TenantSeed(template.schema(), company, workTypes, materials, template.people(), customers, jobs,
            template.quotes(), template.tasks());
    }

    private static boolean looksLikeCompany(String name) {
        return name.matches("(?i).*\\b(oy|oyj|ab|ky|tmi|ay|as oy|ry|säätiö|kunta|kaupunki|seurakunta)\\b.*");
    }

    private static BigDecimal scale(BigDecimal value, BigDecimal factor) {
        return value == null || factor.compareTo(BigDecimal.ONE) == 0 ? value : value.multiply(factor).setScale(2, RoundingMode.HALF_UP);
    }

    private static List<String> clean(List<String> values) {
        return values == null ? List.of() : values.stream().filter(v -> v != null && !v.isBlank()).map(String::trim).limit(20).toList();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
