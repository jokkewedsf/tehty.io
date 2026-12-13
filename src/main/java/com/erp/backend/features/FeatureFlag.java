package com.erp.backend.features;

/**
 * The switches. A switch's value for a company is its company override, else the platform value,
 * else the default here. Add a constant to add a switch; no migration is needed.
 */
public enum FeatureFlag {
    MOBILE_APPS_COMING_SOON(true, "Näytä \"Mobiilisovellukset tulossa\" -ilmoitus"),
    ONBOARDING_CHECKLIST(true, "Näytä uusille yrityksille aloituslista"),
    AI_ASSISTANT(true, "Tekoälyavustaja (luonnokset raporteista, tarjouksista ja laskuista)");

    private final boolean defaultValue;
    private final String description;

    FeatureFlag(boolean defaultValue, String description) {
        this.defaultValue = defaultValue;
        this.description = description;
    }

    public boolean defaultValue() { return defaultValue; }

    public String description() { return description; }

    public static FeatureFlag parse(String key) {
        try {
            return FeatureFlag.valueOf(key);
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Tuntematon ominaisuus: " + key);
        }
    }
}
