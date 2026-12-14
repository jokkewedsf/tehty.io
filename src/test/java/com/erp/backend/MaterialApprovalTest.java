package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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

/** Materials added in the field wait for approval; the office approves them or merges duplicates. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class MaterialApprovalTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void fieldMaterialWaitsAndCanBeMergedIntoAnExistingOne() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        String u = UUID.randomUUID().toString().substring(0, 6);
        JsonNode official = json(call(HttpMethod.POST, "/api/v1/materials", Map.of("name", "Aluslaudoitus 22x100 " + u, "sku", "AL-" + u, "salesPrice", 3.2), owner));
        assertThat(official.get("approved").asBoolean()).isTrue();
        JsonNode field = json(call(HttpMethod.POST, "/api/v1/materials", Map.of("name", "aluslaudoitus 22x100 " + u, "sku", "X-" + u, "salesPrice", 2), tech));
        assertThat(field.get("approved").asBoolean()).isFalse();
        assertThat(field.get("createdByName").asText()).isEqualTo("Mika Korhonen");

        // The field worker uses it on a job at once.
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Materiaalityö", "clientName", "X"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/materials", Map.of("materialId", field.get("id").asLong(), "quantity", 4), tech).andExpect(status().isOk());

        // Field workers can't change approved materials or approve.
        call(HttpMethod.PUT, "/api/v1/materials/" + official.get("id").asLong(), Map.of("name", "Muutettu", "sku", "AL-" + u, "salesPrice", 1), tech).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/materials/" + field.get("id").asLong() + "/approve", null, tech).andExpect(status().isForbidden());

        // The office merges the duplicate: the job row now uses the approved material.
        call(HttpMethod.POST, "/api/v1/materials/" + field.get("id").asLong() + "/merge", Map.of("intoId", official.get("id").asLong()), owner).andExpect(status().isOk());
        JsonNode rows = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/materials", null, owner));
        assertThat(rows.toString()).contains("AL-" + u).doesNotContain("X-" + u);
        boolean gone = true;
        for (JsonNode m : json(call(HttpMethod.GET, "/api/v1/materials", null, owner))) gone &= m.get("id").asLong() != field.get("id").asLong();
        assertThat(gone).isTrue();

        JsonNode another = json(call(HttpMethod.POST, "/api/v1/materials", Map.of("name", "Kiinnike " + u, "sku", "K-" + u), tech));
        assertThat(json(call(HttpMethod.POST, "/api/v1/materials/" + another.get("id").asLong() + "/approve", null, owner).andExpect(status().isOk()))
            .get("approved").asBoolean()).isTrue();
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
