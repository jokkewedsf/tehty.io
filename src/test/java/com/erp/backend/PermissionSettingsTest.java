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
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Käyttöoikeudet for field workers (enforced by the server) and the pay and flex periods in the settings. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PermissionSettingsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void ownerLimitsWhatFieldWorkersMayDo() throws Exception {
        String owner = signUp();
        String tech = invite(owner, "TECHNICIAN");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Toimiston työ", "clientName", "Asiakas Oy"), owner).andExpect(status().isOk())).get("id").asLong();

        // By default a field worker sees every job and may add jobs and materials.
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, tech)).size()).isEqualTo(1);
        call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Asentajan työ", "clientName", "Asiakas Oy"), tech).andExpect(status().isOk());

        ObjectNode settings = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner).andExpect(status().isOk()));
        assertThat(settings.get("permissions").get("techCreateJobs").asBoolean()).isTrue();
        assertThat(settings.get("payroll").get("flexPeriod").asText()).isEqualTo("MONTH");
        settings.set("permissions", JSON.valueToTree(Map.of("techCreateJobs", false, "techSeeAllJobs", false, "techAddMaterials", false)));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk());

        assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, tech)).size()).isZero();
        call(HttpMethod.GET, "/api/v1/projects/" + job, null, tech).andExpect(status().isNotFound());
        call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Ei saa", "clientName", "Asiakas Oy"), tech).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/materials", Map.of("name", "Ruuvi", "salesPrice", 1, "purchasePrice", 0.5, "vat", 25.5), tech).andExpect(status().isForbidden());
        // The office is not limited.
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, owner)).size()).isEqualTo(2);
        call(HttpMethod.GET, "/api/v1/projects/" + job, null, owner).andExpect(status().isOk());
    }

    @Test
    void payAndFlexPeriodsAreChecked() throws Exception {
        String owner = signUp();
        ObjectNode settings = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        settings.set("payroll", JSON.valueToTree(Map.of("payPeriod", "TWO_WEEKS", "flexPeriod", "QUARTER")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        settings.set("payroll", JSON.valueToTree(Map.of("payPeriod", "TWO_WEEKS", "payPeriodStart", "2026-01-05", "flexPeriod", "SOMETIMES")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        settings.set("payroll", JSON.valueToTree(Map.of("payPeriod", "TWO_WEEKS", "payPeriodStart", "2026-01-05", "flexPeriod", "QUARTER")));
        JsonNode saved = json(call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk()));
        assertThat(saved.get("payroll").get("payPeriodStart").asText()).isEqualTo("2026-01-05");
        assertThat(json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner)).get("payroll").get("flexPeriod").asText()).isEqualTo("QUARTER");
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Oikeudet " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "oikeudet-" + u + "@example.fi", "password", "salasana-123"))))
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
