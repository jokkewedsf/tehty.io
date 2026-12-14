package com.erp.backend.services;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Company details by Y-tunnus from the Finnish Trade Register's open data (PRH YTJ open data API v3,
 * {@code GET /companies?businessId=}). Only public register data is asked for, and nothing about the
 * asking company is sent. The address prefers the postal address (type 2) over the street address.
 */
@Service
public class CompanyLookup {

    public record Company(String businessId, String name, String address, String postalCode, String city, String website) {
    }

    private static final Logger log = LoggerFactory.getLogger(CompanyLookup.class);

    private final String url;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public CompanyLookup(@Value("${app.company-lookup.url:https://avoindata.prh.fi/opendata-ytj-api/v3}") String url, ObjectMapper json) {
        this.url = url == null ? "" : url.replaceAll("/+$", "");
        this.json = json;
    }

    public Optional<Company> find(String businessId) {
        String id = businessId == null ? "" : businessId.strip();
        if (!FinnishBusinessId.isValid(id)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Y-tunnus ei ole kelvollinen.");
        if (url.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Yrityshaku ei ole käytössä.");
        JsonNode root;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/companies?businessId=" + URLEncoder.encode(id, StandardCharsets.UTF_8)))
                .timeout(Duration.ofSeconds(10)).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 404) return Optional.empty();
            if (response.statusCode() != 200) throw new IllegalStateException("status " + response.statusCode());
            root = json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (Exception e) {
            log.warn("Company lookup for {} failed: {}", id, e.toString());
            throw unavailable();
        }
        JsonNode company = root.path("companies").path(0);
        if (company.isMissingNode()) return Optional.empty();
        return Optional.of(parse(id, company));
    }

    static Company parse(String id, JsonNode company) {
        String name = null;
        for (JsonNode n : company.path("names")) {
            boolean current = n.path("endDate").isMissingNode() || n.path("endDate").isNull() || n.path("endDate").asText().isEmpty();
            if (current && ("1".equals(n.path("type").asText()) || name == null)) name = text(n.path("name"));
        }
        JsonNode chosen = null;
        for (JsonNode a : company.path("addresses")) {
            if (chosen == null || a.path("type").asInt() == 2) chosen = a;
        }
        String street = null;
        String postCode = null;
        String city = null;
        if (chosen != null) {
            String box = text(chosen.path("postOfficeBox"));
            StringBuilder s = new StringBuilder();
            for (String part : new String[] {text(chosen.path("street")), text(chosen.path("buildingNumber")), text(chosen.path("entrance")),
                text(chosen.path("apartmentNumber"))}) {
                if (part != null) s.append(s.length() == 0 ? "" : " ").append(part);
            }
            street = s.length() > 0 ? s.toString() : box != null ? "PL " + box : null;
            String co = text(chosen.path("co"));
            if (co != null && street != null) street = "c/o " + co + ", " + street;
            postCode = text(chosen.path("postCode"));
            for (JsonNode office : chosen.path("postOffices")) {
                if (city == null || "1".equals(office.path("languageCode").asText())) city = titleCase(text(office.path("city")));
            }
        }
        return new Company(id, name, street, postCode, city, text(company.path("website").path("url")));
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        String v = node.asText().strip();
        return v.isEmpty() ? null : v;
    }

    private static String titleCase(String value) {
        if (value == null) return null;
        StringBuilder out = new StringBuilder();
        boolean start = true;
        for (char c : value.toLowerCase(Locale.forLanguageTag("fi")).toCharArray()) {
            out.append(start ? Character.toUpperCase(c) : c);
            start = c == ' ' || c == '-';
        }
        return out.toString();
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yritysrekisteriin ei saatu yhteyttä. Kirjoita tiedot käsin tai yritä myöhemmin.");
    }
}
