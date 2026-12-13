package com.erp.backend.calendar;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;

/** Microsoft 365 / Outlook.com calendar (default calendar) through Microsoft identity platform and Graph. */
@Component
public class MicrosoftCalendarProvider implements CalendarProvider {

    static final String SCOPE = "openid email offline_access User.Read Calendars.ReadWrite";
    private static final DateTimeFormatter GRAPH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC);

    private final String clientId;
    private final String clientSecret;
    private final String authUrl;
    private final String tokenUrl;
    private final String apiUrl;

    public MicrosoftCalendarProvider(@Value("${app.calendar.microsoft.client-id:}") String clientId,
                                     @Value("${app.calendar.microsoft.client-secret:}") String clientSecret,
                                     @Value("${app.calendar.microsoft.auth-url:https://login.microsoftonline.com/common/oauth2/v2.0/authorize}") String authUrl,
                                     @Value("${app.calendar.microsoft.token-url:https://login.microsoftonline.com/common/oauth2/v2.0/token}") String tokenUrl,
                                     @Value("${app.calendar.microsoft.api-url:https://graph.microsoft.com/v1.0}") String apiUrl) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        this.apiUrl = apiUrl;
    }

    @Override
    public CalendarRows.Provider id() {
        return CalendarRows.Provider.MICROSOFT;
    }

    @Override
    public boolean configured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return authUrl + "?client_id=" + ProviderHttp.encode(clientId) + "&response_type=code&response_mode=query"
            + "&redirect_uri=" + ProviderHttp.encode(redirectUri) + "&scope=" + ProviderHttp.encode(SCOPE)
            + "&prompt=select_account&state=" + ProviderHttp.encode(state);
    }

    @Override
    public Tokens exchange(String code, String redirectUri) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("code", code);
        form.put("redirect_uri", redirectUri);
        form.put("grant_type", "authorization_code");
        form.put("scope", SCOPE);
        JsonNode tokens = ProviderHttp.form(tokenUrl, form);
        return new Tokens(tokens.path("access_token").asText(), tokens.path("refresh_token").asText(null),
            ProviderHttp.expiresAt(tokens), ProviderHttp.emailFromIdToken(tokens, "email", "preferred_username"));
    }

    @Override
    public Tokens refresh(String refreshToken) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("refresh_token", refreshToken);
        form.put("grant_type", "refresh_token");
        form.put("scope", SCOPE);
        JsonNode tokens = ProviderHttp.form(tokenUrl, form);
        return new Tokens(tokens.path("access_token").asText(), tokens.path("refresh_token").asText(null), ProviderHttp.expiresAt(tokens), null);
    }

    @Override
    public String upsert(String accessToken, String externalId, CalendarEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("subject", event.title());
        body.put("body", Map.of("contentType", "text", "content", event.description() == null ? "" : event.description()));
        body.put("start", Map.of("dateTime", GRAPH_TIME.format(event.start()), "timeZone", "UTC"));
        body.put("end", Map.of("dateTime", GRAPH_TIME.format(event.end()), "timeZone", "UTC"));
        body.put("location", Map.of("displayName", event.location() == null ? "" : event.location()));
        body.put("transactionId", event.uid());
        JsonNode result = externalId == null
            ? ProviderHttp.json("POST", apiUrl + "/me/events", accessToken, body, Map.of())
            : ProviderHttp.json("PATCH", apiUrl + "/me/events/" + ProviderHttp.encode(externalId), accessToken, body, Map.of());
        return result.path("id").asText(externalId);
    }

    @Override
    public void delete(String accessToken, String externalId) {
        try {
            ProviderHttp.json("DELETE", apiUrl + "/me/events/" + ProviderHttp.encode(externalId), accessToken, null, Map.of());
        } catch (ProviderException e) {
            if (e.status() != 404 && e.status() != 410) throw e;
        }
    }

    @Override
    public List<Busy> busy(String accessToken, Instant from, Instant to, Set<String> ownEventIds) {
        String url = apiUrl + "/me/calendarView?startDateTime=" + ProviderHttp.encode(from.toString())
            + "&endDateTime=" + ProviderHttp.encode(to.toString()) + "&$top=250&$select=id,start,end,showAs,isCancelled,isAllDay";
        List<Busy> busy = new ArrayList<>();
        for (JsonNode item : ProviderHttp.json("GET", url, accessToken, null, Map.of("Prefer", "outlook.timezone=\"UTC\"")).path("value")) {
            if (ownEventIds.contains(item.path("id").asText()) || item.path("isCancelled").asBoolean()
                || item.path("isAllDay").asBoolean() || "free".equals(item.path("showAs").asText())) continue;
            busy.add(new Busy(utc(item.path("start").path("dateTime").asText()), utc(item.path("end").path("dateTime").asText())));
        }
        return busy;
    }

    @Override
    public void revoke(String accessToken) {
        // Microsoft has no token revocation endpoint for this flow; the tokens are deleted here.
    }

    private static Instant utc(String graphTime) {
        String trimmed = graphTime.length() > 19 ? graphTime.substring(0, 19) : graphTime;
        return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
    }
}
