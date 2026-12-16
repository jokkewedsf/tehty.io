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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Varasto: locations, goods in, moving to a van, using it on a job from the van, counting, and the movement log. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class StockTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void stockMovesBetweenLocationsAndJobs() throws Exception {
        String owner = signUp();
        String tech = invite(owner, "TECHNICIAN");
        long material = json(call(HttpMethod.POST, "/api/v1/materials", Map.of("name", "Putkiliitin 15 mm", "sku", "PL-15", "purchasePrice", 1, "salesPrice", 2,
            "vat", 25.5, "stockQuantity", 4, "reorderPoint", 5), owner).andExpect(status().isOk())).get("id").asLong();
        long store = json(call(HttpMethod.POST, "/api/v1/stock/locations", Map.of("name", "Päävarasto"), owner).andExpect(status().isOk())).get("id").asLong();
        long van = json(call(HttpMethod.POST, "/api/v1/stock/locations", Map.of("name", "Pakettiauto KTA-412"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/stock/locations", Map.of("name", "Oma"), tech).andExpect(status().isForbidden());

        JsonNode item = item(owner, material);
        assertThat(item.get("total").decimalValue()).isEqualByComparingTo("4");
        assertThat(item.get("unlocated").decimalValue()).isEqualByComparingTo("4");
        assertThat(item.get("low").asBoolean()).isTrue();

        call(HttpMethod.POST, "/api/v1/stock/receive", Map.of("materialId", material, "locationId", store, "quantity", 20, "note", "Tukku 123"), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/stock/receive", Map.of("materialId", material, "quantity", 0), owner).andExpect(status().isBadRequest());
        item = item(owner, material);
        assertThat(item.get("total").decimalValue()).isEqualByComparingTo("24");
        assertThat(item.get("low").asBoolean()).isFalse();

        // The field worker fills the van, then uses three on a job straight from the van.
        call(HttpMethod.POST, "/api/v1/stock/move", Map.of("materialId", material, "fromLocationId", store, "toLocationId", van, "quantity", 50), tech).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/v1/stock/move", Map.of("materialId", material, "fromLocationId", store, "toLocationId", van, "quantity", 10), tech).andExpect(status().isOk());
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Vesijohto", "clientName", "As Oy"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/materials", Map.of("materialId", material, "quantity", 3, "locationId", van), tech).andExpect(status().isOk());
        item = item(owner, material);
        assertThat(item.get("total").decimalValue()).isEqualByComparingTo("21");
        assertThat(place(item, van)).isEqualByComparingTo("7");
        assertThat(place(item, store)).isEqualByComparingTo("10");

        // Counting the van finds 6: one is written off.
        call(HttpMethod.POST, "/api/v1/stock/count", Map.of("locationId", van, "lines", List.of(Map.of("materialId", material, "quantity", 6))), owner).andExpect(status().isOk());
        item = item(owner, material);
        assertThat(item.get("total").decimalValue()).isEqualByComparingTo("20");
        assertThat(place(item, van)).isEqualByComparingTo("6");
        call(HttpMethod.DELETE, "/api/v1/stock/locations/" + van, null, owner).andExpect(status().isConflict());

        JsonNode log = json(call(HttpMethod.GET, "/api/v1/stock/movements?materialId=" + material, null, tech).andExpect(status().isOk()));
        List<String> kinds = new java.util.ArrayList<>();
        log.forEach((m) -> kinds.add(m.get("kind").asText()));
        assertThat(kinds).containsExactly("COUNT", "OUT", "MOVE", "MOVE", "IN");
        assertThat(log.get(1).get("projectId").asLong()).isEqualTo(job);
        assertThat(log.get(1).get("createdByName").asText()).isEqualTo("Asen Taja");

        String other = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/stock/locations", null, other)).size()).isZero();
        call(HttpMethod.POST, "/api/v1/stock/receive", Map.of("materialId", material, "quantity", 1), other).andExpect(status().isNotFound());
    }

    private JsonNode item(String token, long material) throws Exception {
        for (JsonNode i : json(call(HttpMethod.GET, "/api/v1/stock", null, token).andExpect(status().isOk()))) if (i.get("materialId").asLong() == material) return i;
        throw new AssertionError("material missing");
    }

    private static java.math.BigDecimal place(JsonNode item, long location) {
        for (JsonNode p : item.get("places")) if (p.get("locationId").asLong() == location) return p.get("quantity").decimalValue();
        return java.math.BigDecimal.ZERO;
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Varasto " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "varasto-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private String invite(String owner, String role) throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode invite = json(call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "asentaja-" + u + "@example.fi",
            "firstName", "Asen", "lastName", "Taja", "role", role), owner).andExpect(status().isCreated()));
        String token = invite.get("link").asText().replaceAll(".*token=", "");
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/invites/accept").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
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
