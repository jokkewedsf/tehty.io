package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.tenancy.TenantScope;

/** Purchase orders: draft, send by email, confirm, receive onto the job, roles and isolation. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PurchaseOrderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void orderIsSentConfirmedAndReceivedOntoTheJob() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Tilaustyö " + unique(), "clientName", "Asiakas Oy",
            "siteAddress", "Työmaankatu 1, Tampere"), owner)).get("id").asLong();
        JsonNode material = json(call(HttpMethod.GET, "/api/v1/materials", null, owner)).get(0);
        String supplier = "tilaukset-" + unique() + "@tukku.example";

        Map<String, Object> free = new HashMap<>(Map.of("description", "Erikoisventtiili DN25", "quantity", 2, "unit", "kpl", "unitPrice", 45.5));
        Map<String, Object> order = new HashMap<>(Map.of("supplierName", "LVI-Tukku Oy", "supplierEmail", supplier,
            "lines", List.of(Map.of("materialId", material.get("id").asLong(), "quantity", 3), free)));
        call(HttpMethod.POST, path(job, ""), order, technician).andExpect(status().isForbidden());
        JsonNode created = json(call(HttpMethod.POST, path(job, ""), order, owner).andExpect(status().isCreated()));
        long id = created.get("id").asLong();
        assertThat(created.get("number").asText()).startsWith("TIL-");
        assertThat(created.get("deliveryAddress").asText()).isEqualTo("Työmaankatu 1, Tampere");
        assertThat(created.get("lines")).hasSize(2);
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");

        call(HttpMethod.POST, path(job, "/" + id + "/receive"), null, owner).andExpect(status().isConflict());
        JsonNode sent = json(call(HttpMethod.POST, path(job, "/" + id + "/send"), null, owner).andExpect(status().isOk()));
        assertThat(sent.get("status").asText()).isEqualTo("SENT");
        Integer queued = TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from email_outbox where recipient = ?", Integer.class, supplier));
        assertThat(queued).isEqualTo(1);
        call(HttpMethod.PUT, path(job, "/" + id), order, owner).andExpect(status().isConflict());
        call(HttpMethod.DELETE, path(job, "/" + id), null, owner).andExpect(status().isConflict());

        call(HttpMethod.POST, path(job, "/" + id + "/status"), Map.of("status", "CONFIRMED"), owner).andExpect(status().isOk());
        int materialsBefore = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/materials", null, owner)).size();
        JsonNode received = json(call(HttpMethod.POST, path(job, "/" + id + "/receive"), null, owner).andExpect(status().isOk()));
        assertThat(received.get("status").asText()).isEqualTo("RECEIVED");
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/materials", null, owner)).size()).isEqualTo(materialsBefore + 1);
        JsonNode costs = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/costs", null, owner));
        assertThat(costs.get(0).get("amount").asDouble()).isEqualTo(91.0);
        call(HttpMethod.POST, path(job, "/" + id + "/receive"), null, owner).andExpect(status().isConflict());

        call(HttpMethod.PUT, path(job, "/" + id + "/invoice"), Map.of("purchaseInvoiceId", 999999), owner).andExpect(status().isBadRequest());
        String other = signUp();
        call(HttpMethod.GET, path(job, ""), null, other).andExpect(status().isNotFound());
    }

    @Test
    void draftsCanBeChangedAndDeleted() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Luonnostyö " + unique(), "clientName", "Asiakas Oy"), owner)).get("id").asLong();
        call(HttpMethod.POST, path(job, ""), Map.of("supplierName", "Tukku", "lines", List.of()), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, path(job, ""), Map.of("supplierName", "Tukku", "supplierEmail", "ei-osoite", "lines", List.of(Map.of("description", "X", "quantity", 1))), owner)
            .andExpect(status().isBadRequest());
        long id = json(call(HttpMethod.POST, path(job, ""), Map.of("supplierName", "Tukku", "lines", List.of(Map.of("description", "Kaapeli", "quantity", 100, "unit", "m"))), owner)
            .andExpect(status().isCreated())).get("id").asLong();
        JsonNode updated = json(call(HttpMethod.PUT, path(job, "/" + id), Map.of("supplierName", "Toinen tukku",
            "lines", List.of(Map.of("description", "Kaapeli", "quantity", 150, "unit", "m", "unitPrice", 1.2))), owner).andExpect(status().isOk()));
        assertThat(updated.get("total").asDouble()).isEqualTo(180.0);
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/hub", null, owner)).get("ordersOpen").asInt()).isEqualTo(1);
        call(HttpMethod.DELETE, path(job, "/" + id), null, owner).andExpect(status().isNoContent());
    }

    private static String path(long job, String rest) {
        return "/api/v1/projects/" + job + "/purchase-orders" + rest;
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Tilaus " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "tilaus-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
