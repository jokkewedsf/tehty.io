package com.erp.backend.calendar;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Small JSON-over-HTTPS helper shared by the calendar providers. */
final class ProviderHttp {

    static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private ProviderHttp() {
    }

    static JsonNode form(String url, Map<String, String> fields) {
        String body = fields.entrySet().stream().filter((entry) -> entry.getValue() != null)
            .map((entry) -> encode(entry.getKey()) + "=" + encode(entry.getValue())).collect(Collectors.joining("&"));
        return send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), true);
    }

    static JsonNode json(String method, String url, String accessToken, Object body, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
            .header("Authorization", "Bearer " + accessToken).header("Accept", "application/json");
        headers.forEach(request::header);
        try {
            HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body));
            if (body != null) request.header("Content-Type", "application/json");
            return send(request.method(method, publisher).build(), false);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode send(HttpRequest request, boolean tokenEndpoint) {
        HttpResponse<String> response;
        try {
            response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException e) {
            throw new CalendarProvider.ProviderException("Kalenteripalveluun ei saatu yhteyttä.", 0, false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CalendarProvider.ProviderException("Keskeytyi.", 0, false);
        }
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            try {
                return response.body() == null || response.body().isBlank() ? JSON.nullNode() : JSON.readTree(response.body());
            } catch (Exception e) {
                throw new CalendarProvider.ProviderException("Kalenteripalvelun vastausta ei voitu lukea.", status, false);
            }
        }
        // A refused refresh token (invalid_grant) or a 401 after refreshing means the user must connect again.
        boolean reconnect = status == 401 || (tokenEndpoint && status == 400 && response.body() != null && response.body().contains("invalid_grant"));
        throw new CalendarProvider.ProviderException("Kalenteripalvelu vastasi " + status + ".", status, reconnect);
    }

    static Instant expiresAt(JsonNode tokens) {
        long seconds = tokens.path("expires_in").asLong(3600);
        return Instant.now().plusSeconds(Math.max(60, seconds - 60));
    }

    /** The email claim of an id_token received straight from the provider's token endpoint over TLS. */
    static String emailFromIdToken(JsonNode tokens, String... claims) {
        String idToken = tokens.path("id_token").asText(null);
        if (idToken == null || idToken.split("\\.").length < 2) return null;
        try {
            JsonNode payload = JSON.readTree(Base64.getUrlDecoder().decode(idToken.split("\\.")[1]));
            for (String claim : claims) {
                if (payload.hasNonNull(claim)) return payload.get(claim).asText();
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
