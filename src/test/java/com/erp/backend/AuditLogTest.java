package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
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

/** Account events are written to the company's audit log, which only its owner can read. */
@SpringBootTest
@AutoConfigureMockMvc
class AuditLogTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "salasana-123";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void ownerSeesTheCompanysAccountEventsAndNoOneElses() throws Exception {
        String email = "audit-" + UUID.randomUUID() + "@example.fi";
        postJson("/api/v1/auth/signup", Map.of("companyName", "Audit Oy " + UUID.randomUUID(), "businessId", "0112038-9",
            "firstName", "Aino", "lastName", "Auditoija", "email", email, "password", PASSWORD));
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("email", email, "password", "väärä salasana"))))
            .andExpect(status().isUnauthorized());
        String token = TestAuth.login(mockMvc, email, PASSWORD);

        JsonNode rows = JSON.readTree(mockMvc.perform(get("/api/v1/admin/audit-log").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        List<String> actions = new ArrayList<>();
        rows.forEach(row -> actions.add(row.get("action").asText()));
        assertThat(actions).containsExactly("auth.login", "auth.login_failed", "account.signup", "tenant.provisioned");
        rows.forEach(row -> {
            // Provisioning runs as the system, with no logged-in user; the rest are the owner's.
            if (!row.get("action").asText().equals("tenant.provisioned")) assertThat(row.get("actor").asText()).isEqualTo(email);
        });
        assertThat(rows.toString()).doesNotContain("väärä salasana").doesNotContain(PASSWORD);

        // The demo company's owner sees only the demo company's entries.
        JsonNode demo = JSON.readTree(mockMvc.perform(get("/api/v1/admin/audit-log")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123")))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        assertThat(demo.toString()).doesNotContain(email);

        mockMvc.perform(get("/api/v1/admin/audit-log").with(TestAuth.as(mockMvc, "field@demo.local", "field123")))
            .andExpect(status().isForbidden());
    }

    private void postJson(String path, Map<String, String> body) throws Exception {
        mockMvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)))
            .andExpect(status().isCreated());
    }
}
