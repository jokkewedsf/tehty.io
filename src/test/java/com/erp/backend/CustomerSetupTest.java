package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Ylläpito > Käyttöönotto: pasted information → draft → the customer's Kenttä is filled; repeat-safe; platform admins only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class CustomerSetupTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AiTest.FakeClaude CLAUDE = AiTest.FakeClaude.start();

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry registry) {
        registry.add("app.ai.anthropic.api-key", () -> "test-key");
        registry.add("app.ai.anthropic.base-url", () -> CLAUDE.url);
    }

    @Autowired private MockMvc mockMvc;

    @Test
    void linkedInformationFillsTheCustomersKentta() throws Exception {
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/platform/tenants").header("Authorization", "Bearer " + admin)
            .header("Idempotency-Key", u).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(Map.of("companyName", "Putki " + u + " Oy",
                "businessId", "0112038-9", "ownerFirstName", "Pia", "ownerLastName", "Putki", "ownerEmail", "pia-" + u + "@example.fi"))))
            .andExpect(status().isCreated()));
        long tenant = created.get("tenantId").asLong();
        String base = "/api/v1/platform/tenants/" + tenant + "/setup";

        // A company user cannot reach it.
        String other = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("companyName", "Muu " + u + " Oy", "businessId", "0112038-9", "firstName", "Aa", "lastName", "Bb",
                "email", "muu-" + u + "@example.fi", "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
        call(HttpMethod.GET, base, null, other).andExpect(status().isForbidden());

        CLAUDE.reply(Map.of(
            "company", Map.of("name", "Putki " + u + " Oy", "businessId", "", "streetAddress", "Putkikuja 3", "postalCode", "00100", "city", "Helsinki",
                "email", "toimisto@putki.fi", "phone", "010 123 4567", "iban", "FI21 1234 5600 0007 85", "bic", "NDEAFIHH", "website", "https://putki.fi"),
            "industry", "LVI",
            "workTypes", List.of(Map.of("name", "Asennustyö", "hourlyRate", 64, "costRate", 39), Map.of("name", "Päivystys", "hourlyRate", 95, "costRate", 0)),
            "materials", List.of(Map.of("name", "Sekoittaja Oras", "sku", "OR-100", "unit", "kpl", "salePrice", 189, "purchasePrice", 120)),
            "customers", List.of(Map.of("name", "As Oy Kuusikko", "businessId", "2481563-4", "type", "COMPANY", "email", "isannointi@kuusikko.fi",
                "phone", "", "address", "Kuusitie 1", "postalCode", "02100", "city", "Espoo")),
            "users", List.of(Map.of("firstName", "Matti", "lastName", "Asentaja", "email", "matti-" + u + "@example.fi", "role", "TECHNICIAN")),
            "notes", "Kustannushinta puuttui päivystykseltä."), 900, 400);
        ObjectNode draft = (ObjectNode) json(call(HttpMethod.POST, base + "/extract", Map.of("text", "Putki Oy, Putkikuja 3 Helsinki. Asennustyö 64 €/h ..."), admin)
            .andExpect(status().isOk()));
        assertThat(draft.get("company").get("iban").asText()).isEqualTo("FI21 1234 5600 0007 85");
        assertThat(draft.get("industry").asText()).isEqualTo("LVI");
        assertThat(draft.get("starterSet").asBoolean()).isFalse();
        assertThat(draft.get("customers").get(0).get("name").asText()).isEqualTo("As Oy Kuusikko");

        JsonNode result = json(call(HttpMethod.POST, base, draft, admin).andExpect(status().isOk()));
        assertThat(result.get("workTypesAdded").asInt() + result.get("workTypesUpdated").asInt()).isEqualTo(2);
        assertThat(result.get("materialsAdded").asInt()).isEqualTo(1);
        assertThat(result.get("customersAdded").asInt()).isEqualTo(1);
        assertThat(result.get("invites").get(0).get("link").asText()).contains("/kutsu/?token=");

        JsonNode current = json(call(HttpMethod.GET, base, null, admin));
        assertThat(current.get("company").get("iban").asText()).isEqualTo("FI2112345600000785");
        assertThat(current.get("company").get("city").asText()).isEqualTo("Helsinki");

        // Applying again (without the new user) updates instead of duplicating.
        draft.set("users", JSON.createArrayNode());
        ((ObjectNode) draft.get("workTypes").get(0)).put("hourlyRate", 66);
        JsonNode again = json(call(HttpMethod.POST, base, draft, admin).andExpect(status().isOk()));
        assertThat(again.get("workTypesAdded").asInt()).isZero();
        assertThat(again.get("materialsAdded").asInt()).isZero();
        assertThat(again.get("materialsUpdated").asInt()).isEqualTo(1);
        assertThat(again.get("customersSkipped").asInt()).isEqualTo(1);

        // The industry starter set adds the template's work types and materials.
        draft.put("starterSet", true);
        JsonNode starter = json(call(HttpMethod.POST, base, draft, admin).andExpect(status().isOk()));
        assertThat(starter.get("workTypesAdded").asInt()).isGreaterThan(0);
        assertThat(starter.get("materialsAdded").asInt()).isGreaterThan(0);

        // A bad IBAN is reported, not saved.
        ((ObjectNode) draft.get("company")).put("iban", "FI00 1234");
        draft.put("starterSet", false);
        JsonNode warned = json(call(HttpMethod.POST, base, draft, admin).andExpect(status().isOk()));
        assertThat(warned.get("warnings").toString()).contains("ei ole kelvollinen");
        assertThat(json(call(HttpMethod.GET, base, null, admin)).get("company").get("iban").asText()).isEqualTo("FI2112345600000785");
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
