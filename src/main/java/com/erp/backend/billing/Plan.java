package com.erp.backend.billing;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

/**
 * The plans in docs/PRICING.md. Prices are euros per month, VAT 0 %; paid yearly, a month costs ten
 * twelfths. Change prices here and in docs/PRICING.md together.
 */
public enum Plan {
    TRIAL("Kokeilu", "0", 5, "0", 100, 25, false),
    DEMO("Demo", "0", 25, "0", 100, 25, false),
    PERUS("Perus", "59", 3, "12", 50, 5, true),
    PRO("Pro", "129", 10, "10", 400, 25, true),
    YRITYS("Yritys", "249", 25, "8", 1200, 100, true),
    /**
     * Oma palvelin: everything in Yritys on the company's own server and database, run and updated by us.
     * Agreed with sales (setup fee, contract); only a platform admin can set it, the owner can't pick it.
     */
    OMA_PALVELIN("Oma palvelin", "790", 50, "6", 3000, 500, true);

    /** What a plan unlocks beyond Perus. Data from a locked feature stays readable; only changes are refused. */
    public enum Feature {
        PURCHASES("Ostolaskut ja kustannusseuranta"),
        PURCHASE_ORDERS("Tilaukset toimittajille"),
        CONTRACT_BILLING("Urakkalaskutus: maksuerät ja urakkatyöt"),
        OWN_FORMS("Omat lomakepohjat"),
        CALENDAR_SYNC("Google- ja Outlook-kalenterit"),
        BOARDS("Useita työtauluja"),
        MAP("Kartta ja reitit"),
        INTEGRATIONS("Rajapintayhteydet taloushallintoon ja verkkolaskutukseen"),
        CUSTOM_DOMAIN("Oma verkko-osoite");

        private final String label;

        Feature(String label) {
            this.label = label;
        }

        public String label() { return label; }
    }

    /** One-time setup of a company's own server (Oma palvelin), VAT 0 %. */
    public static final BigDecimal DEDICATED_SETUP_FEE = new BigDecimal("2500.00");

    public static final BigDecimal AI_PACK_PRICE = new BigDecimal("49.00");
    public static final int AI_PACK_CREDITS = 500;
    public static final BigDecimal AI_TOPUP_PRICE_PER_CREDIT = new BigDecimal("0.12");

    private final String label;
    private final BigDecimal monthlyPrice;
    private final int includedUsers;
    private final BigDecimal extraUserPrice;
    private final int aiCredits;
    private final int storageGb;
    private final boolean paid;

    Plan(String label, String monthlyPrice, int includedUsers, String extraUserPrice, int aiCredits, int storageGb, boolean paid) {
        this.label = label;
        this.monthlyPrice = new BigDecimal(monthlyPrice);
        this.includedUsers = includedUsers;
        this.extraUserPrice = new BigDecimal(extraUserPrice);
        this.aiCredits = aiCredits;
        this.storageGb = storageGb;
        this.paid = paid;
    }

    public Set<Feature> features() {
        return switch (this) {
            case PERUS -> EnumSet.noneOf(Feature.class);
            case YRITYS, OMA_PALVELIN -> EnumSet.allOf(Feature.class);
            default -> EnumSet.complementOf(EnumSet.of(Feature.CUSTOM_DOMAIN, Feature.INTEGRATIONS));
        };
    }

    public boolean has(Feature feature) {
        return features().contains(feature);
    }

    /** The cheapest paid plan with the feature, for "Saatavilla Pro-paketissa". */
    public static Plan cheapestWith(Feature feature) {
        for (Plan plan : new Plan[] {PERUS, PRO, YRITYS}) if (plan.has(feature)) return plan;
        return YRITYS;
    }

    public BigDecimal price(String interval) {
        return "YEARLY".equals(interval) ? monthlyPrice.multiply(BigDecimal.TEN).divide(BigDecimal.valueOf(12), 0, java.math.RoundingMode.HALF_UP).setScale(2)
            : monthlyPrice.setScale(2);
    }

    public String label() { return label; }
    public BigDecimal monthlyPrice() { return monthlyPrice; }
    public int includedUsers() { return includedUsers; }
    public BigDecimal extraUserPrice() { return extraUserPrice; }
    public int aiCredits() { return aiCredits; }
    public int storageGb() { return storageGb; }
    public boolean paid() { return paid; }

    /** Whether the owner can choose the plan in Asetukset > Paketti; Oma palvelin is agreed with sales. */
    public boolean selfService() { return paid && this != OMA_PALVELIN; }

    /** One-time setup fee, VAT 0 %; zero for plans that need none. */
    public BigDecimal setupFee() { return this == OMA_PALVELIN ? DEDICATED_SETUP_FEE : BigDecimal.ZERO.setScale(2); }

    public static Plan of(String value) {
        try {
            return value == null ? TRIAL : Plan.valueOf(value);
        } catch (IllegalArgumentException e) {
            return PRO;
        }
    }
}
