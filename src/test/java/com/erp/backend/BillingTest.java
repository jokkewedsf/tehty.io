package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Plans: what each plan allows, plan changes, expired trials, the next invoice and the platform's billing report. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class BillingTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void perusLocksChangesToProFeaturesButKeepsThemReadable() throws Exception {
        Company c = signUp();
        JsonNode trial = json(call(HttpMethod.GET, "/api/v1/billing", null, c.token()).andExpect(status().isOk()));
        assertThat(trial.get("plan").asText()).isEqualTo("TRIAL");
        assertThat(trial.get("ai").get("included").asInt()).isEqualTo(100);
        assertThat(trial.get("features").toString()).contains("PURCHASES");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Työ", "clientName", "Asiakas Oy"), c.token())).get("id").asLong();

        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "DEMO"), c.token()).andExpect(status().isBadRequest());
        JsonNode perus = json(call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PERUS", "interval", "YEARLY"), c.token()).andExpect(status().isOk()));
        assertThat(perus.get("planLabel").asText()).isEqualTo("Perus");
        assertThat(perus.get("nextInvoice").get(0).get("amount").asDouble()).isEqualTo(49.0);
        assertThat(perus.get("features")).isEmpty();

        Map<String, Object> invoice = Map.of("supplierName", "Tukku Oy", "invoiceNumber", "1", "invoiceDate", "2026-12-01", "netAmount", 10, "vatAmount", 2.55);
        String locked = call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, c.token()).andExpect(status().isPaymentRequired())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(locked).contains("Pro-pakettiin");
        call(HttpMethod.GET, "/api/v1/purchase-invoices", null, c.token()).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/purchase-orders", Map.of("supplierName", "Tukku", "lines", List.of()), c.token())
            .andExpect(status().isPaymentRequired());
        call(HttpMethod.POST, "/api/v1/form-templates", Map.of("name", "Oma", "fields", List.of()), c.token()).andExpect(status().isPaymentRequired());
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/billing", Map.of("billingMode", "FIXED_PRICE"), c.token()).andExpect(status().isPaymentRequired());
        call(HttpMethod.POST, "/api/v1/calendar/connections/google/start", null, c.token()).andExpect(status().isPaymentRequired());
        call(HttpMethod.POST, "/api/v1/boards", Map.of("name", "Eka", "template", "TYOT"), c.token()).andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/boards", Map.of("name", "Toka", "template", "TYHJA"), c.token()).andExpect(status().isPaymentRequired());
        // Core work stays open on Perus.
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/diary", Map.of("date", "2026-12-01", "workDone", "Työtä"), c.token()).andExpect(status().is2xxSuccessful());

        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), c.token()).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, c.token()).andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/boards", Map.of("name", "Toka", "template", "TYHJA"), c.token()).andExpect(status().is2xxSuccessful());
    }

    @Test
    void onlyTheOwnerChangesThePlanAndTheTrialCanExpire() throws Exception {
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        call(HttpMethod.GET, "/api/v1/billing", null, technician).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/billing/ai-packs", null, technician).andExpect(status().isForbidden());

        Company c = signUp();
        call(HttpMethod.POST, "/api/v1/billing/ai-packs", null, c.token()).andExpect(status().isBadRequest());
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        Map<String, Object> expired = new HashMap<>(Map.of("plan", "TRIAL", "trialEndsAt", Instant.now().minus(1, ChronoUnit.DAYS).toString()));
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + c.tenantId() + "/plan", expired, c.token()).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + c.tenantId() + "/plan", expired, admin).andExpect(status().isOk());
        JsonNode summary = json(call(HttpMethod.GET, "/api/v1/billing", null, c.token()));
        assertThat(summary.get("trialExpired").asBoolean()).isTrue();
        assertThat(summary.get("ai").get("available").asInt()).isZero();
        call(HttpMethod.POST, "/api/v1/purchase-invoices", Map.of("supplierName", "X"), c.token()).andExpect(status().isPaymentRequired());
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), c.token()).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/billing", null, c.token())).get("features").toString()).contains("CUSTOM_DOMAIN");
    }

    @Test
    void ownServerPlanIsSetByThePlatformNotChosenByTheOwner() throws Exception {
        Company c = signUp();
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "OMA_PALVELIN"), c.token()).andExpect(status().isBadRequest());
        JsonNode offered = json(call(HttpMethod.GET, "/api/v1/billing", null, c.token()));
        JsonNode own = null;
        for (JsonNode plan : offered.get("plans")) if ("OMA_PALVELIN".equals(plan.get("key").asText())) own = plan;
        assertThat(own).isNotNull();
        assertThat(own.get("selfService").asBoolean()).isFalse();
        assertThat(own.get("setupFee").decimalValue()).isEqualByComparingTo("2500");
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + c.tenantId() + "/plan", Map.of("plan", "OMA_PALVELIN"), admin).andExpect(status().isOk());
        JsonNode summary = json(call(HttpMethod.GET, "/api/v1/billing", null, c.token()));
        assertThat(summary.get("plan").asText()).isEqualTo("OMA_PALVELIN");
        assertThat(summary.get("features").toString()).contains("CUSTOM_DOMAIN", "INTEGRATIONS");
        // The owner can still move down to a self-service plan.
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), c.token()).andExpect(status().isOk());
    }

    @Test
    void platformSeesEachCompanysBillingAndMargin() throws Exception {
        Company c = signUp();
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), c.token()).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/billing/ai-packs", null, c.token()).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/billing/ai-topup", Map.of("enabled", true), c.token()).andExpect(status().isBadRequest());
        JsonNode summary = json(call(HttpMethod.PUT, "/api/v1/billing/ai-topup", Map.of("enabled", true, "ceilingEur", 30), c.token()).andExpect(status().isOk()));
        assertThat(summary.get("ai").get("packBalance").asInt()).isEqualTo(500);
        // 400 a month + 500 in the pack + 30 € / 0.12 € = 250 from top-up.
        assertThat(summary.get("ai").get("available").asInt()).isEqualTo(1150);
        assertThat(summary.get("nextInvoiceTotal").asDouble()).isEqualTo(129 + 49);

        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        JsonNode rows = json(call(HttpMethod.GET, "/api/v1/platform/billing", null, admin).andExpect(status().isOk()));
        JsonNode mine = null;
        for (JsonNode row : rows) if (row.get("tenantId").asLong() == c.tenantId()) mine = row;
        assertThat(mine).isNotNull();
        assertThat(mine.get("planFee").asDouble()).isEqualTo(129.0);
        assertThat(mine.get("aiPacks").asDouble()).isEqualTo(49.0);
        assertThat(mine.get("margin").asDouble()).isEqualTo(178.0);
        String csv = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/platform/billing.csv").header("Authorization", "Bearer " + admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Yritys;Paketti", "178,00");
        call(HttpMethod.GET, "/api/v1/platform/billing", null, c.token()).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private record Company(String token, long tenantId) {
    }

    private Company signUp() throws Exception {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String token = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Paketti " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "paketti-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
        return new Company(token, json(call(HttpMethod.GET, "/api/v1/auth/me", null, token)).get("tenantId").asLong());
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
