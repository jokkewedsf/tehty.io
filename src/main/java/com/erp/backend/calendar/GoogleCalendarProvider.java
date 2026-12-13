package com.erp.backend.calendar;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;

/** Google Calendar (primary calendar) through OAuth 2.0 and the Calendar API v3. */
@Component
public class GoogleCalendarProvider implements CalendarProvider {

    static final String SCOPE = "openid email https://www.googleapis.com/auth/calendar.events";

    private final String clientId;
    private final String clientSecret;
    private final String authUrl;
    private final String tokenUrl;
    private final String apiUrl;
    private final String revokeUrl;

    public GoogleCalendarProvider(@Value("${app.calendar.google.client-id:}") String clientId,
                                  @Value("${app.calendar.google.client-secret:}") String clientSecret,
                                  @Value("${app.calendar.google.auth-url:https://accounts.google.com/o/oauth2/v2/auth}") String authUrl,
                                  @Value("${app.calendar.google.token-url:https://oauth2.googleapis.com/token}") String tokenUrl,
                                  @Value("${app.calendar.google.api-url:https://www.googleapis.com/calendar/v3}") String apiUrl,
                                  @Value("${app.calendar.google.revoke-url:https://oauth2.googleapis.com/revoke}") String revokeUrl) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        this.apiUrl = apiUrl;
        this.revokeUrl = revokeUrl;
    }

    @Override
    public CalendarRows.Provider id() {
        return CalendarRows.Provider.GOOGLE;
    }

    @Override
    public boolean configured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return authUrl + "?client_id=" + ProviderHttp.encode(clientId) + "&redirect_uri=" + ProviderHttp.encode(redirectUri)
            + "&response_type=code&scope=" + ProviderHttp.encode(SCOPE)
            + "&access_type=offline&prompt=consent&include_granted_scopes=true&state=" + ProviderHttp.encode(state);
    }

    @Override
    public Tokens exchange(String code, String redirectUri) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("code", code);
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("redirect_uri", redirectUri);
        form.put("grant_type", "authorization_code");
        JsonNode tokens = ProviderHttp.form(tokenUrl, form);
        return new Tokens(tokens.path("access_token").asText(), tokens.path("refresh_token").asText(null),
            ProviderHttp.expiresAt(tokens), ProviderHttp.emailFromIdToken(tokens, "email"));
    }

    @Override
    public Tokens refresh(String refreshToken) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("refresh_token", refreshToken);
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("grant_type", "refresh_token");
        JsonNode tokens = ProviderHttp.form(tokenUrl, form);
        return new Tokens(tokens.path("access_token").asText(), tokens.path("refresh_token").asText(null), ProviderHttp.expiresAt(tokens), null);
    }

    @Override
    public String upsert(String accessToken, String externalId, CalendarEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("summary", event.title());
        body.put("description", event.description());
        body.put("location", event.location());
        body.put("start", Map.of("dateTime", event.start().toString()));
        body.put("end", Map.of("dateTime", event.end().toString()));
        body.put("extendedProperties", Map.of("private", Map.of("kentta", event.uid())));
        String events = apiUrl + "/calendars/primary/events";
        JsonNode result = externalId == null
            ? ProviderHttp.json("POST", events, accessToken, body, Map.of())
            : ProviderHttp.json("PATCH", events + "/" + ProviderHttp.encode(externalId), accessToken, body, Map.of());
        return result.path("id").asText(externalId);
    }

    @Override
    public void delete(String accessToken, String externalId) {
        try {
            ProviderHttp.json("DELETE", apiUrl + "/calendars/primary/events/" + ProviderHttp.encode(externalId), accessToken, null, Map.of());
        } catch (ProviderException e) {
            if (e.status() != 404 && e.status() != 410) throw e; // already gone
        }
    }

    @Override
    public List<Busy> busy(String accessToken, Instant from, Instant to, Set<String> ownEventIds) {
        String url = apiUrl + "/calendars/primary/events?singleEvents=true&maxResults=250&orderBy=startTime"
            + "&timeMin=" + ProviderHttp.encode(from.toString()) + "&timeMax=" + ProviderHttp.encode(to.toString())
            + "&fields=" + ProviderHttp.encode("items(id,status,transparency,start,end)");
        List<Busy> busy = new ArrayList<>();
        for (JsonNode item : ProviderHttp.json("GET", url, accessToken, null, Map.of()).path("items")) {
            if (ownEventIds.contains(item.path("id").asText()) || "cancelled".equals(item.path("status").asText())
                || "transparent".equals(item.path("transparency").asText())) continue;
            // All-day events (start.date) are not counted as busy hours.
            if (!item.path("start").hasNonNull("dateTime")) continue;
            busy.add(new Busy(java.time.OffsetDateTime.parse(item.path("start").path("dateTime").asText()).toInstant(),
                java.time.OffsetDateTime.parse(item.path("end").path("dateTime").asText()).toInstant()));
        }
        return busy;
    }

    @Override
    public void revoke(String accessToken) {
        try {
            ProviderHttp.form(revokeUrl, Map.of("token", accessToken));
        } catch (ProviderException e) {
            // Revoking is best effort: the tokens are deleted here in any case.
        }
    }
}
