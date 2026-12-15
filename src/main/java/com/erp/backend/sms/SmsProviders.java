package com.erp.backend.sms;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The SMS provider, chosen with SMS_PROVIDER: "log" (default: messages are only written to the log),
 * "gatewayapi" (GatewayAPI, EU; SMS_API_TOKEN) or "twilio" (SMS_ACCOUNT_SID and SMS_API_TOKEN).
 * SMS_API_URL overrides the provider's address (tests use a local stub).
 */
@Configuration
public class SmsProviders {

    private static final Logger log = LoggerFactory.getLogger(SmsProviders.class);

    @Bean
    SmsProvider smsProvider(@Value("${app.sms.provider:log}") String provider, @Value("${app.sms.api-url:}") String apiUrl,
                            @Value("${app.sms.api-token:}") String token, @Value("${app.sms.account-sid:}") String accountSid, ObjectMapper json) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return switch (provider.trim().toLowerCase()) {
            case "gatewayapi" -> new GatewayApi(http, json, apiUrl.isBlank() ? "https://gatewayapi.com/rest/mtsms" : apiUrl, require(token, "SMS_API_TOKEN"));
            case "twilio" -> new Twilio(http, json, apiUrl.isBlank() ? "https://api.twilio.com" : apiUrl, require(accountSid, "SMS_ACCOUNT_SID"), require(token, "SMS_API_TOKEN"));
            default -> new SmsProvider() {
                @Override
                public String send(String sender, String to, String body) {
                    log.info("SMS (not sent, SMS_PROVIDER=log) from {} to {}: {}", sender, to, body);
                    return "log";
                }

                @Override
                public String name() {
                    return "log";
                }
            };
        };
    }

    private static String require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required for the chosen SMS provider");
        return value;
    }

    /** GatewayAPI: POST JSON {sender, message, recipients:[{msisdn}]}, token as the basic-auth user. */
    record GatewayApi(HttpClient http, ObjectMapper json, String url, String token) implements SmsProvider {
        @Override
        public String send(String sender, String to, String body) throws Exception {
            String payload = json.writeValueAsString(Map.of("sender", sender, "message", body,
                "recipients", List.of(Map.of("msisdn", Long.parseLong(to.substring(1))))));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString((token + ":").getBytes(StandardCharsets.UTF_8)))
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("GatewayAPI " + response.statusCode() + ": " + cut(response.body()));
            JsonNode ids = json.readTree(response.body()).path("ids");
            return ids.isArray() && ids.size() > 0 ? ids.get(0).asText() : "";
        }

        @Override
        public String name() {
            return "gatewayapi";
        }
    }

    /** Twilio: POST form To, From, Body to /2010-04-01/Accounts/{sid}/Messages.json with basic auth. */
    record Twilio(HttpClient http, ObjectMapper json, String base, String sid, String token) implements SmsProvider {
        @Override
        public String send(String sender, String to, String body) throws Exception {
            String form = "To=" + enc(to) + "&From=" + enc(sender) + "&Body=" + enc(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/2010-04-01/Accounts/" + sid + "/Messages.json")).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString((sid + ":" + token).getBytes(StandardCharsets.UTF_8)))
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) throw new IllegalStateException("Twilio " + response.statusCode() + ": " + cut(response.body()));
            return json.readTree(response.body()).path("sid").asText("");
        }

        @Override
        public String name() {
            return "twilio";
        }

        private static String enc(String s) {
            return URLEncoder.encode(s, StandardCharsets.UTF_8);
        }
    }

    private static String cut(String s) {
        return s == null ? "" : s.length() > 300 ? s.substring(0, 300) : s;
    }
}
