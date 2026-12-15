package com.erp.backend.push;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Push senders by platform. Android goes through Firebase Cloud Messaging (FCM_PROJECT_ID and
 * FCM_SERVICE_ACCOUNT_JSON), iPhone through Apple (APNS_KEY_ID, APNS_TEAM_ID, APNS_PRIVATE_KEY,
 * APNS_TOPIC, APNS_SANDBOX). Without those settings notifications are only written to the log.
 */
@Component
public class PushProviders {

    private static final Logger log = LoggerFactory.getLogger(PushProviders.class);

    private final PushProvider android;
    private final PushProvider ios;

    public PushProviders(ObjectMapper json,
                         @Value("${app.push.fcm.project-id:}") String fcmProject,
                         @Value("${app.push.fcm.service-account:}") String fcmAccount,
                         @Value("${app.push.fcm.url:https://fcm.googleapis.com}") String fcmUrl,
                         @Value("${app.push.apns.key-id:}") String apnsKeyId,
                         @Value("${app.push.apns.team-id:}") String apnsTeam,
                         @Value("${app.push.apns.private-key:}") String apnsKey,
                         @Value("${app.push.apns.topic:}") String apnsTopic,
                         @Value("${app.push.apns.sandbox:false}") boolean sandbox,
                         @Value("${app.push.apns.url:}") String apnsUrl) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).version(HttpClient.Version.HTTP_2).build();
        this.android = fcmProject.isBlank() || fcmAccount.isBlank() ? logging("android")
            : new Fcm(http, json, fcmUrl, fcmProject, fcmAccount);
        this.ios = apnsKeyId.isBlank() || apnsTeam.isBlank() || apnsKey.isBlank() || apnsTopic.isBlank() ? logging("ios")
            : new Apns(http, json, apnsUrl.isBlank() ? (sandbox ? "https://api.sandbox.push.apple.com" : "https://api.push.apple.com") : apnsUrl,
                apnsKeyId, apnsTeam, apnsKey, apnsTopic);
    }

    public PushProvider forPlatform(String platform) {
        return "ios".equals(platform) ? ios : android;
    }

    private static PushProvider logging(String platform) {
        return (token, title, body, data) -> {
            log.info("Push (not sent, no {} push settings) to {}…: {} – {}", platform, token.substring(0, Math.min(8, token.length())), title, body);
            return PushProvider.Outcome.SENT;
        };
    }

    /** FCM HTTP v1: an OAuth token from the service account (cached), then messages:send. */
    static final class Fcm implements PushProvider {
        private final HttpClient http;
        private final ObjectMapper json;
        private final String url;
        private final String project;
        private final String clientEmail;
        private final String tokenUri;
        private final PrivateKey key;
        private String accessToken;
        private Instant accessUntil = Instant.EPOCH;

        Fcm(HttpClient http, ObjectMapper json, String url, String project, String serviceAccountJson) {
            this.http = http;
            this.json = json;
            this.url = url;
            this.project = project;
            try {
                JsonNode account = json.readTree(serviceAccountJson);
                this.clientEmail = account.path("client_email").asText();
                this.tokenUri = account.path("token_uri").asText("https://oauth2.googleapis.com/token");
                this.key = Jwt.privateKey(account.path("private_key").asText(), "RSA");
            } catch (Exception e) {
                throw new IllegalStateException("FCM_SERVICE_ACCOUNT_JSON ei ole kelvollinen palvelutilin avain", e);
            }
        }

        private synchronized String accessToken() throws Exception {
            if (accessToken != null && Instant.now().isBefore(accessUntil)) return accessToken;
            long now = Instant.now().getEpochSecond();
            String claims = json.writeValueAsString(Map.of("iss", clientEmail, "scope", "https://www.googleapis.com/auth/firebase.messaging",
                "aud", tokenUri, "iat", now, "exp", now + 3600));
            String assertion = Jwt.sign("{\"alg\":\"RS256\",\"typ\":\"JWT\"}", claims, key, false);
            String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8) + "&assertion=" + assertion;
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(tokenUri)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("FCM-tunnistus epäonnistui: " + response.statusCode());
            JsonNode body = json.readTree(response.body());
            accessToken = body.path("access_token").asText();
            accessUntil = Instant.now().plusSeconds(Math.max(60, body.path("expires_in").asLong(3600) - 120));
            return accessToken;
        }

        @Override
        public Outcome send(String token, String title, String body, Map<String, String> data) throws Exception {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("token", token);
            message.put("notification", Map.of("title", title, "body", body));
            if (data != null && !data.isEmpty()) message.put("data", data);
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url + "/v1/projects/" + project + "/messages:send"))
                .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + accessToken()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("message", message)))).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) return Outcome.SENT;
            if (response.statusCode() == 404 || response.body().contains("UNREGISTERED")) return Outcome.INVALID_TOKEN;
            throw new IllegalStateException("FCM " + response.statusCode() + ": " + cut(response.body()));
        }
    }

    /** APNs: a provider token (ES256 JWT, renewed every 50 minutes) and one HTTP/2 POST per device. */
    static final class Apns implements PushProvider {
        private final HttpClient http;
        private final ObjectMapper json;
        private final String url;
        private final String keyId;
        private final String team;
        private final String topic;
        private final PrivateKey key;
        private String jwt;
        private Instant jwtUntil = Instant.EPOCH;

        Apns(HttpClient http, ObjectMapper json, String url, String keyId, String team, String pem, String topic) {
            this.http = http;
            this.json = json;
            this.url = url;
            this.keyId = keyId;
            this.team = team;
            this.topic = topic;
            try {
                this.key = Jwt.privateKey(pem, "EC");
            } catch (Exception e) {
                throw new IllegalStateException("APNS_PRIVATE_KEY ei ole kelvollinen .p8-avain", e);
            }
        }

        private synchronized String token() throws Exception {
            if (jwt != null && Instant.now().isBefore(jwtUntil)) return jwt;
            jwt = Jwt.sign("{\"alg\":\"ES256\",\"kid\":\"" + keyId + "\"}", "{\"iss\":\"" + team + "\",\"iat\":" + Instant.now().getEpochSecond() + "}", key, true);
            jwtUntil = Instant.now().plus(Duration.ofMinutes(50));
            return jwt;
        }

        @Override
        public Outcome send(String deviceToken, String title, String body, Map<String, String> data) throws Exception {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("aps", Map.of("alert", Map.of("title", title, "body", body), "sound", "default"));
            if (data != null) payload.putAll(data);
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url + "/3/device/" + deviceToken)).timeout(Duration.ofSeconds(20))
                .header("authorization", "bearer " + token()).header("apns-topic", topic).header("apns-push-type", "alert")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) return Outcome.SENT;
            if (response.statusCode() == 410 || response.body().contains("BadDeviceToken") || response.body().contains("Unregistered")) return Outcome.INVALID_TOKEN;
            throw new IllegalStateException("APNs " + response.statusCode() + ": " + cut(response.body()));
        }
    }

    private static String cut(String s) {
        return s == null ? "" : s.length() > 300 ? s.substring(0, 300) : s;
    }
}
