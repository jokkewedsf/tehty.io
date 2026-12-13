package com.erp.backend.map;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Finds coordinates for a Finnish street address with a Nominatim-compatible search service
 * (OpenStreetMap's public one by default in production; app.map.geocoder.url points elsewhere, for
 * example a paid or self-hosted one). Without a URL, nothing is looked up. Only the address is sent,
 * never the customer's name.
 */
@Component
public class Geocoder {

    public record Point(double latitude, double longitude) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String url;
    private final String contact;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public Geocoder(@Value("${app.map.geocoder.url:}") String url, @Value("${app.map.geocoder.contact:}") String contact) {
        this.url = url == null ? "" : url.replaceAll("/+$", "");
        this.contact = contact == null ? "" : contact;
    }

    public boolean enabled() {
        return !url.isEmpty();
    }

    /** Empty when the address is not found; an exception when the service cannot be reached. */
    public Optional<Point> find(String address) throws Exception {
        String query = URLEncoder.encode(address, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/search?format=jsonv2&limit=1&countrycodes=fi&q=" + query))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", "Kentta-field-service/1.0" + (contact.isEmpty() ? "" : " (" + contact + ")"))
            .header("Accept-Language", "fi")
            .GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("Geocoder answered " + response.statusCode());
        JsonNode results = JSON.readTree(response.body());
        if (!results.isArray() || results.isEmpty()) return Optional.empty();
        JsonNode first = results.get(0);
        return Optional.of(new Point(first.path("lat").asDouble(), first.path("lon").asDouble()));
    }
}
