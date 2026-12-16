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

/** View choices: each person reads and writes only their own, known keys only, small values only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PreferenceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void eachPersonKeepsTheirOwnView() throws Exception {
        String a = signUp();
        String b = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/me/preferences/job-view", null, a).andExpect(status().isOk())).get("value").isNull()).isTrue();

        Map<String, Object> view = Map.of("tiles", List.of("info", "work", "files"), "infoCards", List.of("contacts", "details"), "stats", true);
        call(HttpMethod.PUT, "/api/v1/me/preferences/job-view", view, a).andExpect(status().isNoContent());
        call(HttpMethod.PUT, "/api/v1/me/preferences/job-view", Map.of("tiles", List.of("info", "billing")), a).andExpect(status().isNoContent());
        JsonNode saved = json(call(HttpMethod.GET, "/api/v1/me/preferences/job-view", null, a).andExpect(status().isOk())).get("value");
        assertThat(saved.get("tiles").toString()).isEqualTo("[\"info\",\"billing\"]");

        // Another company's person does not see it.
        assertThat(json(call(HttpMethod.GET, "/api/v1/me/preferences/job-view", null, b)).get("value").isNull()).isTrue();

        // Unknown keys, non-objects and oversized values are refused.
        call(HttpMethod.PUT, "/api/v1/me/preferences/anything", view, a).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/me/preferences/job-view", List.of("info"), a).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/me/preferences/job-view", Map.of("x", "y".repeat(5000)), a).andExpect(status().isBadRequest());

        // Back to the default.
        call(HttpMethod.DELETE, "/api/v1/me/preferences/job-view", null, a).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/me/preferences/job-view", null, a)).get("value").isNull()).isTrue();
    }

    @Test
    void jobRemembersWhoChangedItLast() throws Exception {
        String a = signUp();
        JsonNode job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Työ", "clientName", "Asiakas Oy"), a).andExpect(status().isOk()));
        assertThat(job.get("updatedByName").asText()).isEqualTo("Aa Bb");
        assertThat(job.get("updatedAt").isNull()).isFalse();
        JsonNode changed = json(call(HttpMethod.PUT, "/api/v1/projects/" + job.get("id").asLong(), Map.of("status", "ON_HOLD"), a).andExpect(status().isOk()));
        assertThat(changed.get("updatedByName").asText()).isEqualTo("Aa Bb");
        assertThat(changed.get("status").asText()).isEqualTo("ON_HOLD");
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Näkymä " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "nakyma-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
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
