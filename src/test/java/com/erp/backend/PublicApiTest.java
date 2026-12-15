package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.publicapi.WebhookTargets;
import com.erp.backend.publicapi.Webhooks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/** Public API: API keys (Yritys, owner only, shown once), signed webhooks with retries, and customer messages. */
@SpringBootTest(properties = {"app.email.send-interval=PT1H", "app.webhooks.allow-local=true", "app.webhooks.interval=PT1H"})
@AutoConfigureMockMvc
class PublicApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private Webhooks webhooks;

    @Test
    void apiKeysActInTheirCompanyWithTheirAccessAndCanBeRevoked() throws Exception {
        String owner = signup();
        call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Raportointi", "access", "READ"), owner).andExpect(status().isPaymentRequired());
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), owner).andExpect(status().isOk());
        JsonNode read = json(call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Raportointi", "access", "READ"), owner).andExpect(status().isOk()));
        String readKey = read.get("secret").asText();
        assertThat(readKey).startsWith("kt_");
        String writeKey = json(call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Integraatio", "access", "WRITE"), owner)).get("secret").asText();

        // The list never shows the secret again.
        String listed = json(call(HttpMethod.GET, "/api/v1/developer/keys", null, owner)).toString();
        assertThat(listed).contains("Raportointi").doesNotContain(readKey);

        withKey(HttpMethod.GET, "/api/v1/projects", null, readKey).andExpect(status().isOk());
        withKey(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Ei saa"), readKey).andExpect(status().isForbidden());
        withKey(HttpMethod.POST, "/api/v1/projects", Map.of("name", "API-työ", "clientName", "Rajapinta Oy"), writeKey).andExpect(status().isOk());
        // A key cannot manage keys, even a write key.
        withKey(HttpMethod.GET, "/api/v1/developer/keys", null, writeKey).andExpect(status().isForbidden());
        withKey(HttpMethod.GET, "/api/v1/projects", null, "kt_vaara-avain").andExpect(status().isUnauthorized());

        // The demo company's data is not visible to this company's key.
        String demo = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long demoJob = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Demo " + unique(), "clientName", "X"), demo)).get("id").asLong();
        withKey(HttpMethod.GET, "/api/v1/projects/" + demoJob, null, readKey).andExpect(status().is4xxClientError());

        call(HttpMethod.DELETE, "/api/v1/developer/keys/" + read.get("key").get("id").asLong(), null, owner).andExpect(status().isNoContent());
        withKey(HttpMethod.GET, "/api/v1/projects", null, readKey).andExpect(status().isUnauthorized());
    }

    @Test
    void webhooksAreSignedAndRetried() throws Exception {
        List<String[]> received = new CopyOnWriteArrayList<>();
        int[] reply = {500};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", (exchange) -> {
            received.add(new String[] {exchange.getRequestHeaders().getFirst("X-Kentta-Event"), exchange.getRequestHeaders().getFirst("X-Kentta-Signature"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)});
            exchange.sendResponseHeaders(reply[0], -1);
            exchange.close();
        });
        server.start();
        try {
            String owner = signup();
            call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), owner).andExpect(status().isOk());
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
            call(HttpMethod.POST, "/api/v1/developer/webhooks", Map.of("url", url, "events", List.of("nonsense")), owner).andExpect(status().isBadRequest());
            JsonNode created = json(call(HttpMethod.POST, "/api/v1/developer/webhooks", Map.of("url", url, "events", List.of("job.completed", "survey.answered")), owner)
                .andExpect(status().isOk()));
            String secret = created.get("secret").asText();

            long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Webhook-työ", "clientName", "Asiakas Oy"), owner)).get("id").asLong();
            call(HttpMethod.PUT, "/api/v1/projects/" + job, Map.of("status", "COMPLETED"), owner).andExpect(status().isOk());
            call(HttpMethod.PUT, "/api/v1/projects/" + job, Map.of("status", "COMPLETED"), owner).andExpect(status().isOk());

            // First attempt fails with 500 and is scheduled again; nothing is delivered twice.
            webhooks.sendDue();
            assertThat(received).hasSize(1);
            JsonNode log = json(call(HttpMethod.GET, "/api/v1/developer/webhooks", null, owner));
            JsonNode delivery = log.get("deliveries").get(0);
            assertThat(delivery.get("status").asText()).isEqualTo("PENDING");
            assertThat(delivery.get("lastStatusCode").asInt()).isEqualTo(500);
            webhooks.sendDue();
            assertThat(received).hasSize(1);

            // A test ping is due at once and succeeds.
            reply[0] = 204;
            call(HttpMethod.POST, "/api/v1/developer/webhooks/" + created.get("hook").get("id").asLong() + "/test", null, owner).andExpect(status().isNoContent());
            webhooks.sendDue();
            String[] ping = received.get(received.size() - 1);
            assertThat(ping[0]).isEqualTo("ping");
            String[] jobEvent = received.get(0);
            assertThat(jobEvent[0]).isEqualTo("job.completed");
            assertThat(JSON.readTree(jobEvent[2]).get("data").get("jobId").asLong()).isEqualTo(job);
            String timestamp = jobEvent[1].substring(2, jobEvent[1].indexOf(','));
            assertThat(jobEvent[1]).endsWith("v1=" + Webhooks.sign(secret, timestamp + "." + jobEvent[2]));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void webhookAddressesMustBePublicHttps() {
        WebhookTargets strict = new WebhookTargets(false);
        for (String url : new String[] {"http://example.com/x", "https://127.0.0.1/x", "https://10.0.0.5/x", "https://169.254.169.254/latest", "https://[::1]/x", "https://localhost/x", "ftp://example.com"}) {
            assertThatThrownBy(() -> strict.check(url)).as(url).isInstanceOf(ResponseStatusException.class);
        }
    }

    @Test
    void customerMessagesUseReadyTextsAndAreKeptOnTheJob() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Viesti " + unique() + " Oy", "email", "asiakas@example.fi"), owner)).get("id").asLong();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Viestityö", "clientName", "Viesti Oy", "customerId", customer, "siteAddress", "Kauppakatu 1, Kuopio"), owner))
            .get("id").asLong();
        JsonNode draft = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/messages/draft?kind=ON_THE_WAY&eta=20", null, technician).andExpect(status().isOk()));
        assertThat(draft.get("recipient").asText()).isEqualTo("asiakas@example.fi");
        assertThat(draft.get("body").asText()).contains("matkalla kohteeseen Kauppakatu 1, Kuopio", "20 minuutin");
        call(HttpMethod.GET, "/api/v1/projects/" + job + "/messages/draft?kind=OUTO", null, owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/messages", Map.of("kind", "ON_THE_WAY", "subject", draft.get("subject").asText(), "body", draft.get("body").asText()), technician)
            .andExpect(status().isOk());
        JsonNode list = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/messages", null, owner));
        assertThat(list.get(0).get("kind").asText()).isEqualTo("ON_THE_WAY");
        assertThat(list.get(0).get("recipient").asText()).isEqualTo("asiakas@example.fi");

        long noEmail = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Ilman sähköpostia", "clientName", "X"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/projects/" + noEmail + "/messages", Map.of("kind", "FREE", "subject", "Hei", "body", "Teksti"), owner).andExpect(status().isBadRequest());
    }

    @Test
    void automationToolsSubscribeWithAWriteKey() throws Exception {
        String owner = signup();
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), owner).andExpect(status().isOk());
        String readKey = json(call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Luku", "access", "READ"), owner)).get("secret").asText();
        String writeKey = json(call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Zapier", "access", "WRITE"), owner)).get("secret").asText();
        Map<String, String> sub = Map.of("url", "https://hooks.zapier.com/hooks/standard/1/abc", "event", "invoice.paid");
        withKey(HttpMethod.POST, "/api/v1/hooks", sub, readKey).andExpect(status().isForbidden());
        withKey(HttpMethod.POST, "/api/v1/hooks", Map.of("url", "https://hooks.zapier.com/x", "event", "nope"), writeKey).andExpect(status().isBadRequest());
        long id = json(withKey(HttpMethod.POST, "/api/v1/hooks", sub, writeKey).andExpect(status().isCreated())).get("id").asLong();
        JsonNode listed = json(call(HttpMethod.GET, "/api/v1/developer/webhooks", null, owner));
        assertThat(listed.get("webhooks").toString()).contains("hooks.zapier.com").contains("invoice.paid");
        // The key can identify its company, as the automation tool's connection test does.
        assertThat(json(withKey(HttpMethod.GET, "/api/v1/auth/me", null, writeKey).andExpect(status().isOk())).get("company").asText()).startsWith("Api ");
        JsonNode sample = json(withKey(HttpMethod.GET, "/api/v1/hooks/samples/invoice.paid", null, writeKey).andExpect(status().isOk()));
        assertThat(sample.get("data").get("status").asText()).isEqualTo("PAID");
        withKey(HttpMethod.DELETE, "/api/v1/hooks/" + id, null, writeKey).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/developer/webhooks", null, owner)).get("webhooks")).isEmpty();
    }

    private String signup() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Api " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "api-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private ResultActions withKey(HttpMethod method, String path, Object body, String key) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path).header("X-Api-Key", key);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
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
