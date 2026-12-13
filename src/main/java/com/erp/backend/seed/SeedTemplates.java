package com.erp.backend.seed;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** The industry demo templates in src/main/resources/demo-templates, as tenant-seed.v1. */
@Component
public class SeedTemplates {

    /** Industry code (company.industry) → template file and Finnish name. */
    public static final Map<String, String> INDUSTRIES = Map.of(
        "LVI", "LVI ja putkityöt", "SAHKO", "Sähkötyöt", "RAKENNUS", "Rakentaminen ja remontit", "KIINTEISTO", "Kiinteistöhuolto");

    private final ObjectMapper json;

    public SeedTemplates(ObjectMapper json) {
        this.json = json;
    }

    public List<String> industries() {
        return List.of("LVI", "SAHKO", "RAKENNUS", "KIINTEISTO");
    }

    public TenantSeed template(String industry) {
        if (industry == null || !INDUSTRIES.containsKey(industry)) throw new IllegalArgumentException("Tuntematon toimiala");
        String file = "/demo-templates/" + industry.toLowerCase(Locale.ROOT) + ".json";
        try (InputStream in = SeedTemplates.class.getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException("Mallia ei löydy: " + file);
            return json.readValue(in, TenantSeed.class);
        } catch (IOException e) {
            throw new IllegalStateException("Malli ei kelpaa: " + file, e);
        }
    }

    public String write(TenantSeed seed) {
        try {
            return json.writeValueAsString(seed);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public TenantSeed read(String text) {
        try {
            return json.readValue(text, TenantSeed.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("Aineisto ei ole kelvollista tenant-seed.v1-JSONia: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Aineistoa ei voitu lukea", e);
        }
    }
}
