package com.erp.backend.settings;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A company's settings (Asetukset), as in Jobi's admin screens. Every part has a default, so a company
 * that never opens the settings works as before. Stored as JSON (company_settings).
 */
public record CompanySettings(Invoicing invoicing, TimeRules time, Calendar calendar, Jobs jobs, Sms sms, Reviews reviews,
                              Permissions permissions, Payroll payroll) {

    /** Invoices: a second bank account, website, default late-payment interest and purchase margin, trade names. */
    public record Invoicing(String secondIban, String secondBic, String website, BigDecimal lateInterest, BigDecimal purchaseMarginPercent,
                            boolean hideProductCodes, String reminderText, List<String> tradeNames) {
    }

    /** Time entry: rounding, default times, lunch break, overlap check, required description, mileage extras. */
    public record TimeRules(int roundingMinutes, String defaultStart, String defaultEnd, int lunchMinutes, boolean autoLunch,
                            boolean preventOverlap, boolean requireDescription, List<String> kmExtras) {
    }

    /** Work calendar: the working day and colour categories for jobs. */
    public record Calendar(String dayStart, String dayEnd, List<Category> categories) {
    }

    public record Category(String name, String color) {
    }

    /** Jobs: own names for the job statuses, statuses hidden from field workers, business divisions. */
    public record Jobs(Map<String, String> statusLabels, List<String> hiddenFromTechnicians, List<String> divisions) {
    }

    /** Text messages to customers: a reminder the day before a visit, and the sender name shown on the phone. */
    public record Sms(boolean dayBeforeReminder, String sender) {
    }

    /** After a 4–5 star survey answer, the customer is offered this review page (e.g. the company's Google review link). */
    public record Reviews(String reviewUrl) {
    }

    /**
     * Käyttöoikeudet: what field workers may do beyond their own work. All on by default, as before;
     * the server enforces each one.
     */
    public record Permissions(boolean techCreateJobs, boolean techSeeAllJobs, boolean techAddMaterials) {
    }

    /**
     * Palkanmaksukausi and liukuman seurantajakso: the pay period (MONTH, TWO_WEEKS or WEEK, the two
     * shorter ones counted from payPeriodStart) and the period over which flex time is followed
     * (WEEK, MONTH, QUARTER or YEAR).
     */
    public record Payroll(String payPeriod, String payPeriodStart, String flexPeriod) {
    }

    public static final String DEFAULT_REMINDER = "Hei! Laskunne on erääntynyt. Pyydämme maksamaan laskun pikaisesti laskun viitenumeroa käyttäen. "
        + "Jos olette jo maksaneet laskun, tämä muistutus on aiheeton.";

    public static CompanySettings defaults() {
        return new CompanySettings(
            new Invoicing(null, null, null, new BigDecimal("8.00"), BigDecimal.ZERO.setScale(2), false, DEFAULT_REMINDER, List.of()),
            new TimeRules(0, "08:00", "16:00", 30, false, false, false, List.of("Peräkärry", "Yli 80 kg kuorma", "Raskas kuorma")),
            new Calendar("07:00", "17:00", List.of(new Category("Suunnittelu", "#14b8a6"), new Category("Asennustyö", "#3b82f6"),
                new Category("Purkutyö", "#f59e0b"), new Category("Rakentaminen", "#22c55e"))),
            new Jobs(Map.of(), List.of(), List.of()),
            new Sms(false, null),
            new Reviews(null),
            new Permissions(true, true, true),
            new Payroll("MONTH", null, "MONTH"));
    }
}
