package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** A write sent twice with the same Idempotency-Key happens once (the phone's offline queue relies on it). */
@SpringBootTest
@AutoConfigureMockMvc
class IdempotencyTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aRepeatedWriteReturnsTheFirstAnswerAndHappensOnce() throws Exception {
        String token = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long project = JSON.readTree(mockMvc.perform(get("/api/v1/projects").header("Authorization", "Bearer " + token))
            .andReturn().getResponse().getContentAsString()).get(0).get("id").asLong();
        long workType = JSON.readTree(mockMvc.perform(get("/api/v1/worktypes").header("Authorization", "Bearer " + token))
            .andReturn().getResponse().getContentAsString()).get(0).get("id").asLong();
        String description = "Idempotenssitesti " + UUID.randomUUID();
        String body = JSON.writeValueAsString(Map.of("projectId", project, "workTypeId", workType, "workDate", "2026-12-01",
            "startTime", "08:00", "endTime", "10:00", "breakMinutes", 0, "description", description));
        String key = UUID.randomUUID().toString();

        String first = mockMvc.perform(post("/api/v1/timesheets").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(post("/api/v1/timesheets").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().is2xxSuccessful()).andExpect(header().string("Idempotent-Replay", "true"))
            .andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);
        assertThat(entries(token, description)).isEqualTo(1);

        // The same key for a different request is refused, not silently replayed.
        mockMvc.perform(post("/api/v1/customers").header("Authorization", "Bearer " + token).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Toinen\", \"type\": \"COMPANY\"}"))
            .andExpect(status().is(422));

        // Without a key every request counts.
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/timesheets").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is2xxSuccessful());
        }
        assertThat(entries(token, description)).isEqualTo(3);
    }

    private long entries(String token, String description) throws Exception {
        JsonNode rows = JSON.readTree(mockMvc.perform(get("/api/v1/timesheets?from=2026-12-01&to=2026-12-01")
            .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString());
        long count = 0;
        for (JsonNode row : rows) if (description.equals(row.path("description").asText())) count++;
        return count;
    }
}
