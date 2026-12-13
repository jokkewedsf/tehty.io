package com.erp.backend.seed;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * {@code tenant-seed.v1}: a whole company described as data. Industry demo templates, demos made from
 * a prospect's company information and (later) data imports all use it, so one validator
 * ({@link SeedValidator}) and one transactional importer ({@link SeedImporter}) serve them all.
 *
 * <p>Dates are days relative to the day of import ({@code day = -3} is three days ago), so a demo is
 * always current. Records refer to each other by {@code key} (customers, people, jobs) or by code
 * (work types) and SKU (materials). Amounts are euros without VAT.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record TenantSeed(
    String schema,
    Company company,
    List<WorkType> workTypes,
    List<Material> materials,
    List<Person> people,
    List<Customer> customers,
    List<Job> jobs,
    List<Quote> quotes,
    List<Task> tasks) {

    public static final String SCHEMA = "tenant-seed.v1";

    /** industry: LVI, SAHKO, RAKENNUS or KIINTEISTO. */
    public record Company(String name, String businessId, String industry, String streetAddress, String postalCode,
                          String city, String email, String phone, String iban, Integer paymentTermDays, String logoDataUrl) {
    }

    public record WorkType(String code, String name, BigDecimal hourlyRate, BigDecimal costRate) {
    }

    public record Material(String sku, String name, String category, String supplier, BigDecimal purchasePrice,
                           BigDecimal salesPrice, BigDecimal stock) {
    }

    /** role: TECHNICIAN or OFFICE. */
    public record Person(String key, String firstName, String lastName, String role, String phone) {
    }

    /** type: COMPANY or PRIVATE. */
    public record Customer(String key, String name, String type, String businessId, String email, String phone,
                           String address, String city) {
    }

    /**
     * status: PLANNING, ACTIVE, ON_HOLD or COMPLETED. billingMode: TIME_AND_MATERIAL (default) or
     * FIXED_PRICE. {@code invoice} bills the job's hours and materials at the end.
     */
    public record Job(String key, String customer, String name, String siteAddress, String description, String status,
                      Integer startDay, Integer endDay, Integer progress, BigDecimal budget, String billingMode,
                      Integer workSharePercent, Visit visit, List<CheckItem> checklist, List<Photo> photos,
                      List<BudgetLine> budgetLines, List<Hours> hours, List<MaterialUse> materials,
                      List<Instalment> instalments, List<ExtraWork> extraWorks, Invoice invoice, String fieldNotes) {
    }

    /** status: SCHEDULED, EN_ROUTE, ON_SITE or DONE. Times "HH:mm". */
    public record Visit(String technician, Integer day, String start, String end, String status) {
    }

    public record CheckItem(String label, Boolean done) {
    }

    /** kind: BEFORE, AFTER or DETAIL; drawn as a simple illustration with the caption. */
    public record Photo(String kind, String caption) {
    }

    /** costType: LABOUR, MATERIAL, SUBCONTRACT, EQUIPMENT or OTHER. */
    public record BudgetLine(String code, String name, String costType, BigDecimal amount, BigDecimal hours) {
    }

    public record Hours(String person, String workType, Integer day, String start, String end, Integer breakMinutes,
                        String description, Boolean approved) {
    }

    public record MaterialUse(String sku, BigDecimal quantity) {
    }

    /** {@code invoiced} bills the instalment on import. */
    public record Instalment(String name, BigDecimal amount, Integer day, Boolean invoiced) {
    }

    /** status: PENDING, APPROVED or REJECTED. */
    public record ExtraWork(String title, String description, BigDecimal amount, String status, String decidedBy) {
    }

    /** status: SENT, PAID or OVERDUE; issued {@code day} days from today. */
    public record Invoice(String status, Integer day) {
    }

    /** status: DRAFT, SENT, ACCEPTED or REJECTED. */
    public record Quote(String customer, String title, String workType, BigDecimal laborHours, List<MaterialUse> lines,
                        BigDecimal marginPercent, String status) {
    }

    /** priority: LOW, NORMAL, HIGH or URGENT. status: NOT_STARTED, IN_PROGRESS, WAITING or COMPLETED. */
    public record Task(String job, String assignee, String title, String priority, String status, Integer dueDay) {
    }
}
