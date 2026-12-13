package com.erp.backend.ai;

/**
 * The AI features. Each one produces a draft that a person reviews before anything is saved.
 * The prompt is in resources/ai/prompts/&lt;name&gt;.md and the draft's JSON schema in
 * resources/ai/schemas/&lt;name&gt;.json; the platform admin can override prompt, model and effort.
 */
public enum AiFeature {
    JOB_REPORT("Työraportti muistiinpanoista", false, "medium"),
    FORM_FILL("Lomakkeen täyttö kuvista", false, "medium"),
    CHECKLIST("Tehtävälistan ehdotus", false, "low"),
    WORK_DESCRIPTION("Työn kuvaus asiakkaalle", false, "low"),
    QUOTE_FROM_REQUEST("Tarjous tarjouspyynnöstä", true, "medium"),
    INVOICE_CHECK("Laskun tarkistus", true, "medium"),
    JOB_INSIGHT("Työn tilannekatsaus", true, "medium"),
    COMPLAINT_TRIAGE("Reklamaation käsittely", true, "medium"),
    SUPPLIER_INVOICE("Ostolaskun luku", true, "medium"),
    DEMO_COMPANY("Demo yrityksen tiedoista", true, "low"),
    IMPORT_MAPPING("Tuonnin sarakkeiden tunnistus", true, "low");

    private final String label;
    private final boolean officeOnly;
    private final String defaultEffort;

    AiFeature(String label, boolean officeOnly, String defaultEffort) {
        this.label = label;
        this.officeOnly = officeOnly;
        this.defaultEffort = defaultEffort;
    }

    public String label() { return label; }

    /** Technicians can't use it (money, customers or purchases). */
    public boolean officeOnly() { return officeOnly; }

    public String defaultEffort() { return defaultEffort; }

    public String resourceName() { return name().toLowerCase().replace('_', '-'); }
}
