package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** The quote pipeline: request → priced → sent → won or lost, owner and follow-up, CSV. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class QuotePipelineTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void requestIsPricedSentAndDecided() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        String unique = unique();
        Map<String, Object> request = new HashMap<>(Map.of("clientName", "Asunto Oy Pyyntö " + unique, "title", "Kylpyhuoneen remontti " + unique,
            "description", "Asiakas soitti: 6 m² kylpyhuone, laatat ja lattiakaivo.", "source", "Puhelin", "ownerId", 1,
            "followUpDate", LocalDate.now().plusDays(3).toString()));
        call(HttpMethod.POST, "/api/v1/quotes/requests", request, technician).andExpect(status().isForbidden());
        JsonNode created = json(call(HttpMethod.POST, "/api/v1/quotes/requests", request, owner).andExpect(status().isCreated()));
        long id = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("REQUEST");
        assertThat(created.get("ownerId").asLong()).isEqualTo(1);
        assertThat(created.get("source").asText()).isEqualTo("Puhelin");
        String number = created.get("quoteNumber").asText();

        call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "SENT"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/quotes/" + id + "/share", null, owner).andExpect(status().isBadRequest());

        JsonNode workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0);
        JsonNode priced = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/price", Map.of("title", "Kylpyhuoneen remontti " + unique,
            "workTypeId", workType.get("id").asLong(), "laborHours", 20, "marginPercent", 15), owner).andExpect(status().isOk()));
        assertThat(priced.get("status").asText()).isEqualTo("DRAFT");
        assertThat(priced.get("quoteNumber").asText()).isEqualTo(number);
        assertThat(priced.get("ownerId").asLong()).isEqualTo(1);
        assertThat(priced.get("subtotal").asDouble()).isPositive();

        call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "SENT"), owner).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "REJECTED"), owner).andExpect(status().isBadRequest());
        JsonNode lost = json(call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "REJECTED", "lostReason", "Hinta liian korkea"), owner)
            .andExpect(status().isOk()));
        assertThat(lost.get("lostReason").asText()).isEqualTo("Hinta liian korkea");
        assertThat(lost.get("decidedAt").isNull()).isFalse();
        JsonNode won = json(call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "ACCEPTED"), owner).andExpect(status().isOk()));
        assertThat(won.get("lostReason").isNull()).isTrue();

        // An owner from another company is refused.
        String other = signUp();
        long otherUser = json(call(HttpMethod.GET, "/api/v1/auth/me", null, other)).get("userId").asLong();
        call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("ownerId", otherUser), owner).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/quotes/" + id + "/pipeline", Map.of("status", "ACCEPTED"), other).andExpect(status().isNotFound());
    }

    @Test
    void csvIsExcelFriendlyAndSafe() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        call(HttpMethod.POST, "/api/v1/quotes/requests", Map.of("clientName", "Kaava Oy " + unique(), "title", "=HYPERLINK(\"http://x\";\"klikkaa\")"), owner)
            .andExpect(status().isCreated());
        var response = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/quotes/export.csv").header("Authorization", "Bearer " + owner))
            .andExpect(status().isOk()).andReturn().getResponse();
        String csv = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(csv).startsWith("﻿Numero;Otsikko;Asiakas;Vaihe");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://x\"\";\"\"klikkaa\"\")\"");
        assertThat(csv).doesNotContain(";=HYPERLINK");
        assertThat(csv).contains("Tarjouspyyntö");
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Putki " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "putki-" + unique + "@example.fi", "password", "salasana-123"))))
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
