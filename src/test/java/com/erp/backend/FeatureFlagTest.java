package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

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

/** Feature switches: default, platform value, per-company override, and who may change them. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class FeatureFlagTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FLAG = "MOBILE_APPS_COMING_SOON";

    @Autowired private MockMvc mockMvc;

    @Test
    void companyOverrideWinsOverPlatformValueWhichWinsOverDefault() throws Exception {
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        Company a = signUp();
        Company b = signUp();
        try {
            call(HttpMethod.GET, "/api/v1/features", null, a.token()).andExpect(status().isOk())
                .andExpect(jsonPath("$." + FLAG).value(true));

            call(HttpMethod.PUT, "/api/v1/platform/features/" + FLAG, setting(false), admin).andExpect(status().isOk());
            call(HttpMethod.GET, "/api/v1/features", null, a.token()).andExpect(jsonPath("$." + FLAG).value(false));

            call(HttpMethod.PUT, "/api/v1/platform/tenants/" + a.id() + "/features/" + FLAG, setting(true), admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.key == '" + FLAG + "')].companyValue").value(true));
            call(HttpMethod.GET, "/api/v1/features", null, a.token()).andExpect(jsonPath("$." + FLAG).value(true));
            call(HttpMethod.GET, "/api/v1/features", null, b.token()).andExpect(jsonPath("$." + FLAG).value(false));

            call(HttpMethod.PUT, "/api/v1/platform/tenants/" + a.id() + "/features/" + FLAG, setting(null), admin).andExpect(status().isOk());
            call(HttpMethod.GET, "/api/v1/features", null, a.token()).andExpect(jsonPath("$." + FLAG).value(false));
        } finally {
            call(HttpMethod.PUT, "/api/v1/platform/features/" + FLAG, setting(null), admin).andExpect(status().isOk());
        }
        call(HttpMethod.GET, "/api/v1/features", null, b.token()).andExpect(jsonPath("$." + FLAG).value(true));
    }

    @Test
    void onlyPlatformAdminsChangeSwitches() throws Exception {
        Company a = signUp();
        call(HttpMethod.PUT, "/api/v1/platform/features/" + FLAG, setting(false), a.token()).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + a.id() + "/features/" + FLAG, setting(false), a.token())
            .andExpect(status().isForbidden());
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        call(HttpMethod.PUT, "/api/v1/platform/features/NO_SUCH_SWITCH", setting(true), admin).andExpect(status().isNotFound());
        assertThat(mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/features")).andReturn().getResponse().getStatus())
            .isIn(401, 403);
    }

    record Company(long id, String token) {
    }

    private Company signUp() throws Exception {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        var session = JSON.readTree(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kytkin " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kytkin-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return new Company(session.get("tenantId").asLong(), session.get("token").asText());
    }

    private static Map<String, Object> setting(Boolean enabled) {
        Map<String, Object> body = new HashMap<>();
        body.put("enabled", enabled);
        return body;
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }
}
