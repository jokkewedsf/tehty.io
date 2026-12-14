package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.observability.Monitoring;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Monitoring: request ids, requests counted per company, errors grouped by cause, platform admins only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class MonitoringTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private Monitoring monitoring;

    @Test
    void countsRequestsAndGroupsErrors() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode signup = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Seuranta " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "seuranta-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated()));
        String token = signup.get("token").asText();
        long tenantId = json(get("/api/v1/auth/me", token)).get("tenantId").asLong();

        // Every answer carries a request id; a sensible one from the caller is kept.
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/customers").header("Authorization", "Bearer " + token).header("X-Request-Id", "asiakas-pyynto-1"))
            .andExpect(status().isOk()).andExpect(header().string("X-Request-Id", "asiakas-pyynto-1"));
        for (int i = 0; i < 3; i++) get("/api/v1/customers", token).andExpect(status().isOk()).andExpect(header().exists("X-Request-Id"));

        // The same bug twice in one company is one row with two occurrences.
        for (int i = 0; i < 2; i++) monitoring.recordError(tenantId, new IllegalStateException("rikki " + u), "GET", "/api/v1/test", "req-" + i);

        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        get("/api/v1/platform/monitoring", token).andExpect(status().isForbidden());
        JsonNode overview = json(get("/api/v1/platform/monitoring", admin).andExpect(status().isOk()));
        JsonNode usage = null;
        for (JsonNode c : overview.get("companies")) if (c.get("tenantId").asLong() == tenantId) usage = c;
        assertThat(usage).isNotNull();
        assertThat(usage.get("requests").asLong()).isGreaterThanOrEqualTo(5);
        JsonNode error = null;
        for (JsonNode e : overview.get("errors")) if (e.get("message").asText().equals("rikki " + u)) error = e;
        assertThat(error).isNotNull();
        assertThat(error.get("occurrences").asInt()).isEqualTo(2);
        assertThat(error.get("location").asText()).contains("MonitoringTest");

        mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/platform/monitoring/errors/" + error.get("id").asLong() + "/resolve")
            .header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
        JsonNode after = json(get("/api/v1/platform/monitoring", admin));
        for (JsonNode e : after.get("errors")) assertThat(e.get("id").asLong()).isNotEqualTo(error.get("id").asLong());
    }

    private ResultActions get(String path, String token) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.get(path).header("Authorization", "Bearer " + token));
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }
}
