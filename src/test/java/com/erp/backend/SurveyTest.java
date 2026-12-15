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

/** Customer satisfaction: a link per job, one answer per link, results on the job and the company summary. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class SurveyTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void customerAnswersOnceAndTheOfficeSeesTheResult() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Palaute " + UUID.randomUUID().toString().substring(0, 6), "clientName", "Asiakas Oy"), owner))
            .get("id").asLong();
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/surveys", Map.of("send", false), technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/surveys", Map.of("send", true), owner).andExpect(status().isBadRequest());
        String url = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/surveys", Map.of("send", false), owner).andExpect(status().isCreated())).get("url").asText();
        assertThat(url).contains("/palaute/?t=");
        String token = url.substring(url.indexOf("t=") + 2);

        JsonNode page = json(mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/portal/surveys/" + token)).andExpect(status().isOk()));
        assertThat(page.get("answered").asBoolean()).isFalse();
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/portal/surveys/vaara")).andExpect(status().isNotFound());
        answer(token, Map.of("score", 7)).andExpect(status().isBadRequest());
        answer(token, Map.of("score", 5, "recommend", 9, "comment", "Siisti ja nopea työ.")).andExpect(status().isOk());
        answer(token, Map.of("score", 1)).andExpect(status().isConflict());

        JsonNode surveys = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/surveys", null, owner));
        assertThat(surveys.get(0).get("score").asInt()).isEqualTo(5);
        assertThat(surveys.get(0).get("comment").asText()).isEqualTo("Siisti ja nopea työ.");
        JsonNode summary = json(call(HttpMethod.GET, "/api/v1/surveys/summary", null, owner));
        assertThat(summary.get("answered").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(summary.get("latest").toString()).contains("Siisti ja nopea työ.");
        call(HttpMethod.GET, "/api/v1/surveys/summary", null, technician).andExpect(status().isForbidden());
    }

    @Test
    void happyCustomersAreOfferedTheReviewPage() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        com.fasterxml.jackson.databind.node.ObjectNode settings = (com.fasterxml.jackson.databind.node.ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        settings.set("reviews", JSON.valueToTree(Map.of("reviewUrl", "http://example.com")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        settings.set("reviews", JSON.valueToTree(Map.of("reviewUrl", "https://g.page/r/kentta-demo/review")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk());
        try {
            String happy = token(owner);
            JsonNode good = json(answer(happy, Map.of("score", 5, "recommend", 10)).andExpect(status().isOk()));
            assertThat(good.get("reviewUrl").asText()).isEqualTo("https://g.page/r/kentta-demo/review");
            String unhappy = token(owner);
            JsonNode poor = json(answer(unhappy, Map.of("score", 3)).andExpect(status().isOk()));
            assertThat(poor.has("reviewUrl")).isFalse();
        } finally {
            settings.set("reviews", JSON.valueToTree(java.util.Collections.singletonMap("reviewUrl", null)));
            call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk());
        }
    }

    private String token(String owner) throws Exception {
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Arvio " + UUID.randomUUID().toString().substring(0, 6), "clientName", "Asiakas Oy"), owner)).get("id").asLong();
        String url = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/surveys", Map.of("send", false), owner).andExpect(status().isCreated())).get("url").asText();
        return url.substring(url.indexOf("t=") + 2);
    }

    private ResultActions answer(String token, Object body) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/portal/surveys/" + token).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body)));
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
