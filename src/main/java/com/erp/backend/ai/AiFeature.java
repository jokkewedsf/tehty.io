package com.erp.backend.ai;

/**
 * The AI features. Each one produces a draft that a person reviews before anything is saved.
 * The prompt is in resources/ai/prompts/&lt;name&gt;.md and the draft's JSON schema in
 * resources/ai/schemas/&lt;name&gt;.json; the platform admin can override prompt, model and effort.
 */
public enum AiFeature {
    JOB_REPORT("Työraportti muistiinpanoista", false, "medium", 1, true),
    FORM_FILL("Lomakkeen täyttö kuvista", false, "medium", 2, false),
    CHECKLIST("Tehtävälistan ehdotus", false, "low", 1, false),
    WORK_DESCRIPTION("Työn kuvaus asiakkaalle", false, "low", 1, false),
    QUOTE_FROM_REQUEST("Tarjous tarjouspyynnöstä", true, "medium", 2, true),
    INVOICE_CHECK("Laskun tarkistus", true, "medium", 3, false),
    JOB_INSIGHT("Työn tilannekatsaus", true, "medium", 2, false),
    COMPLAINT_TRIAGE("Reklamaation käsittely", true, "medium", 2, false),
    SUPPLIER_INVOICE("Ostolaskun luku", true, "medium", 3, false),
    DEMO_COMPANY("Demo yrityksen tiedoista", true, "low", 0, false),
    IMPORT_MAPPING("Tuonnin sarakkeiden tunnistus", true, "low", 1, false),
    CUSTOMER_SETUP("Asiakkaan käyttöönotto tiedoista", true, "medium", 0, false);

    private final String label;
    private final boolean officeOnly;
    private final String defaultEffort;
    private final int defaultCredits;
    private final boolean photosCostMore;

    AiFeature(String label, boolean officeOnly, String defaultEffort, int defaultCredits, boolean photosCostMore) {
        this.label = label;
        this.officeOnly = officeOnly;
        this.defaultEffort = defaultEffort;
        this.defaultCredits = defaultCredits;
        this.photosCostMore = photosCostMore;
    }

    /** AI credits a draft uses (docs/PRICING.md); one more with photos for the features that read them. */
    public int defaultCredits() { return defaultCredits; }

    public boolean photosCostMore() { return photosCostMore; }

    public String label() { return label; }

    /** Technicians can't use it (money, customers or purchases). */
    public boolean officeOnly() { return officeOnly; }

    public String defaultEffort() { return defaultEffort; }

    public String resourceName() { return name().toLowerCase().replace('_', '-'); }
}
