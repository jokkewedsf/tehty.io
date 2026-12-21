package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

import com.erp.backend.repositories.OutboxEmailRepository;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The website request form and the customer portal (sign-in link, quotes, visits, new request). */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class CustomerPortalTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private OutboxEmailRepository emails;

    @Test
    void websiteRequestsBecomeQuoteRequestsAndCustomersSeeTheirPortal() throws Exception {
        String owner = signUp();
        JsonNode settings = json(call(HttpMethod.GET, "/api/v1/request-form", null, owner).andExpect(status().isOk()));
        String key = settings.get("formKey").asText();
        assertThat(settings.get("enabled").asBoolean()).isFalse();
        assertThat(settings.get("formUrl").asText()).endsWith("/pyynto/?f=" + key);
        publicCall(HttpMethod.GET, "/api/v1/portal/form/" + key, null).andExpect(status().isNotFound());

        JsonNode saved = json(call(HttpMethod.PUT, "/api/v1/request-form", Map.of("enabled", true, "intro", "Kerro, mitä tarvitset.",
            "services", List.of("Ilmalämpöpumpun asennus", "Huolto", "Huolto"), "thanks", "Kiitos! Soitamme päivän sisällä."), owner).andExpect(status().isOk()));
        assertThat(saved.get("services").size()).isEqualTo(2);
        JsonNode form = json(publicCall(HttpMethod.GET, "/api/v1/portal/form/" + key, null).andExpect(status().isOk()));
        assertThat(form.get("services").get(0).asText()).isEqualTo("Ilmalämpöpumpun asennus");

        // Checks, and a bot filling the hidden field gets thanks but nothing is saved.
        publicCall(HttpMethod.POST, "/api/v1/portal/form/" + key, Map.of("name", "Maija", "description", "Pumppu")).andExpect(status().isBadRequest());
        publicCall(HttpMethod.POST, "/api/v1/portal/form/" + key, Map.of("name", "Maija", "email", "maija@example.fi")).andExpect(status().isBadRequest());
        String u = UUID.randomUUID().toString().substring(0, 6);
        String email = "maija-" + u + "@example.fi";
        publicCall(HttpMethod.POST, "/api/v1/portal/form/" + key, Map.of("name", "Botti", "email", "b@example.fi", "description", "x", "website", "http://spam")).andExpect(status().isOk());
        Map<String, Object> request = new HashMap<>(Map.of("name", "Maija Mäkelä", "email", email, "phone", "040 123 4567", "address", "Oskarintie 4",
            "postalCode", "90440", "city", "Kempele", "service", "Ilmalämpöpumpun asennus", "description", "Haluaisin tarjouksen ilmalämpöpumpusta."));
        request.put("preferredDate", "2027-01-15");
        JsonNode sent = json(publicCall(HttpMethod.POST, "/api/v1/portal/form/" + key, request).andExpect(status().isOk()));
        assertThat(sent.get("message").asText()).contains("Soitamme");
        JsonNode quotes = json(call(HttpMethod.GET, "/api/v1/quotes", null, owner));
        assertThat(quotes.size()).isEqualTo(1);
        assertThat(quotes.get(0).get("status").asText()).isEqualTo("REQUEST");
        assertThat(quotes.toString()).contains("Ilmalämpöpumpun asennus").doesNotContain("Botti");
        JsonNode customers = json(call(HttpMethod.GET, "/api/v1/customers", null, owner));
        assertThat(customers.size()).isEqualTo(1);
        long customer = customers.get(0).get("id").asLong();
        assertThat(customers.get(0).get("postalCode").asText()).isEqualTo("90440");
        // The same e-mail again is the same customer.
        publicCall(HttpMethod.POST, "/api/v1/portal/form/" + key, Map.of("name", "Maija", "email", email.toUpperCase(), "description", "Myös huolto")).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/customers", null, owner)).size()).isEqualTo(1);
        assertThat(TenantScope.asSystem(() -> emails.findAll().stream().anyMatch((m) -> email.equals(m.getRecipient()) && m.getSubject().startsWith("Kiitos")))).isTrue();

        // A coming visit for the customer.
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Pumpun asennus", "clientName", "Maija Mäkelä", "customerId", customer), owner)).get("id").asLong();
        String when = LocalDate.now().plusDays(3) + "T08:00:00";
        long me = json(call(HttpMethod.GET, "/api/v1/technicians", null, owner)).get(0).get("id").asLong();
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/schedule", Map.of("technicianId", me, "scheduledStart", when,
            "scheduledEnd", LocalDate.now().plusDays(3) + "T11:00:00"), owner).andExpect(status().isOk());

        // The office sends the portal link; the customer opens it.
        JsonNode link = json(call(HttpMethod.POST, "/api/v1/customers/" + customer + "/portal-link", Map.of("send", true), owner).andExpect(status().isOk()));
        assertThat(link.get("to").asText()).isEqualTo(email);
        String token = link.get("url").asText().replaceAll(".*\\?t=", "");
        JsonNode hub = json(publicCall(HttpMethod.GET, "/api/v1/portal/customer/" + token, null).andExpect(status().isOk()));
        assertThat(hub.get("customerName").asText()).isEqualTo("Maija Mäkelä");
        assertThat(hub.get("quotes").size()).isEqualTo(2);
        assertThat(hub.get("visits").get(0).get("name").asText()).isEqualTo("Pumpun asennus");
        assertThat(hub.get("services").size()).isEqualTo(2);
        publicCall(HttpMethod.GET, "/api/v1/portal/customer/not-a-real-token-at-all-xyz", null).andExpect(status().isNotFound());

        // A new request from the portal.
        publicCall(HttpMethod.POST, "/api/v1/portal/customer/" + token + "/request", Map.of("description", "")).andExpect(status().isBadRequest());
        publicCall(HttpMethod.POST, "/api/v1/portal/customer/" + token + "/request", Map.of("service", "Huolto", "description", "Vuosihuolto keväällä"))
            .andExpect(status().isOk());
        assertThat(json(publicCall(HttpMethod.GET, "/api/v1/portal/customer/" + token, null)).get("quotes").size()).isEqualTo(3);

        // Sign-in by e-mail: always the same answer; a known address gets a link.
        int before = TenantScope.asSystem(() -> (int) emails.findAll().stream().filter((m) -> email.equals(m.getRecipient()) && m.getSubject().startsWith("Asiakasportaali")).count());
        publicCall(HttpMethod.POST, "/api/v1/portal/customer/login", Map.of("formKey", key, "email", "nobody@example.fi")).andExpect(status().isOk());
        publicCall(HttpMethod.POST, "/api/v1/portal/customer/login", Map.of("formKey", key, "email", email)).andExpect(status().isOk());
        int after = TenantScope.asSystem(() -> (int) emails.findAll().stream().filter((m) -> email.equals(m.getRecipient()) && m.getSubject().startsWith("Asiakasportaali")).count());
        assertThat(after).isEqualTo(before + 1);

        // A new key closes the old form address.
        call(HttpMethod.POST, "/api/v1/request-form/new-key", null, owner).andExpect(status().isOk());
        publicCall(HttpMethod.GET, "/api/v1/portal/form/" + key, null).andExpect(status().isNotFound());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Portaali " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "portaali-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions publicCall(HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path);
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
