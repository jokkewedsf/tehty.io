package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.sms.CustomerSms;
import com.erp.backend.sms.PhoneNumbers;
import com.erp.backend.sms.SmsOutbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;

/** Text messages: arrival notice, the evening reminder (once), mobile numbers only, sent through GatewayAPI (a stub here). */
@SpringBootTest(properties = {"app.email.send-interval=PT1H", "app.sms.send-interval=PT1H", "app.sms.provider=gatewayapi", "app.sms.api-token=test-token"})
@AutoConfigureMockMvc
class SmsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String[]> RECEIVED = new CopyOnWriteArrayList<>();
    private static final HttpServer SERVER = start();

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/rest/mtsms", (exchange) -> {
                RECEIVED.add(new String[] {exchange.getRequestHeaders().getFirst("Authorization"), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)});
                byte[] reply = "{\"ids\":[4242]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void sms(DynamicPropertyRegistry registry) {
        registry.add("app.sms.api-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/rest/mtsms");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private SmsOutbox outbox;
    @Autowired private CustomerSms customerSms;

    @Test
    void phoneNumbers() {
        assertThat(PhoneNumbers.toE164("040 123 4567")).isEqualTo("+358401234567");
        assertThat(PhoneNumbers.toE164("+358 50 765 4321")).isEqualTo("+358507654321");
        assertThat(PhoneNumbers.toE164("00358401234567")).isEqualTo("+358401234567");
        assertThat(PhoneNumbers.toE164("abc")).isNull();
        assertThat(PhoneNumbers.isFinnishMobile("+35891234567")).isFalse();
    }

    @Test
    void arrivalAndEveningReminder() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 6);
        JsonNode signup = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("companyName", "Viesti " + u + " Oy", "businessId", "0112038-9",
                "firstName", "Ville", "lastName", "Viesti", "email", "viesti-" + u + "@example.fi", "password", "salasana-123")))).andExpect(status().isCreated()));
        String owner = signup.get("token").asText();
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Matti Asiakas", "phone", "040 123 4567"), owner)).get("id").asLong();
        long landline = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Lanka Oy", "phone", "09 123 4567"), owner)).get("id").asLong();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Huolto", "clientName", "Matti Asiakas", "customerId", customer, "siteAddress", "Katu 1, Espoo"), owner)).get("id").asLong();
        long job2 = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Lanka", "clientName", "Lanka Oy", "customerId", landline), owner)).get("id").asLong();

        // On the way: one message, through the provider.
        RECEIVED.clear();
        JsonNode sent = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/sms/arrival", Map.of("minutes", 20), owner).andExpect(status().isOk()));
        assertThat(sent.get("message").asText()).contains("Ville saapuu kohteeseen noin 20 minuutin kuluttua");
        call(HttpMethod.POST, "/api/v1/projects/" + job2 + "/sms/arrival", Map.of("minutes", 20), owner).andExpect(status().isBadRequest());
        outbox.sendDue();
        assertThat(RECEIVED).hasSize(1);
        JsonNode payload = JSON.readTree(RECEIVED.get(0)[1]);
        assertThat(payload.get("recipients").get(0).get("msisdn").asLong()).isEqualTo(358401234567L);
        assertThat(payload.get("sender").asText()).isEqualTo("Viesti" + u.substring(0, 5));
        assertThat(RECEIVED.get(0)[0]).startsWith("Basic ");
        JsonNode history = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/sms", null, owner));
        assertThat(history.get(0).get("status").asText()).isEqualTo("SENT");

        // Evening reminder for tomorrow's visit, only when turned on, and only once.
        String tomorrow = LocalDate.now(java.time.ZoneId.of("Europe/Helsinki")).plusDays(1) + "T09:30:00";
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/schedule", Map.of("scheduledStart", tomorrow), owner).andExpect(status().isOk());
        RECEIVED.clear();
        customerSms.sendReminders();
        outbox.sendDue();
        assertThat(RECEIVED).isEmpty();
        ObjectNode settings = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        settings.set("sms", JSON.valueToTree(Map.of("dayBeforeReminder", true, "sender", "Ääkkönen")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        settings.set("sms", JSON.valueToTree(Map.of("dayBeforeReminder", true, "sender", "Viesti Oy")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk());
        customerSms.sendReminders();
        customerSms.sendReminders();
        outbox.sendDue();
        assertThat(RECEIVED).hasSize(1);
        JsonNode reminder = JSON.readTree(RECEIVED.get(0)[1]);
        assertThat(reminder.get("message").asText()).contains("tulee huomenna").contains("klo 9.30").contains("Katu 1, Espoo");
        assertThat(reminder.get("sender").asText()).isEqualTo("Viesti Oy");
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }
}
