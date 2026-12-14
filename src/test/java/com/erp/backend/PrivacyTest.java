package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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

/** GDPR: company export (owner only, no secrets, own rows only), personal export, owner deletion. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PrivacyTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void exportHoldsOwnDataWithoutSecrets() throws Exception {
        String[] a = signUp();
        String[] b = signUp();
        call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Oma Asiakas " + a[1], "email", "oma@example.fi"), a[0]).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Vieras Asiakas " + b[1]), b[0]).andExpect(status().isOk());

        byte[] zip = call(HttpMethod.GET, "/api/v1/admin/company/export", null, a[0]).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        Map<String, String> files = unzip(zip);
        assertThat(files).containsKeys("LUEMINUT.txt", "yritys.json", "taulut/customers.json", "taulut/users.json");
        assertThat(files.get("taulut/customers.json")).contains("Oma Asiakas " + a[1]).doesNotContain("Vieras Asiakas");
        String all = String.join("\n", files.values());
        assertThat(all).contains(a[2]).doesNotContain(b[2]).doesNotContain("\"password\"").doesNotContain("$2a$");

        // Only the owner exports or deletes the company.
        String office = invite(a[0], "OFFICE");
        call(HttpMethod.GET, "/api/v1/admin/company/export", null, office).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/admin/company/delete", Map.of("confirmName", "Tietosuoja " + a[1] + " Oy"), office).andExpect(status().isForbidden());

        // Everyone gets their own data.
        JsonNode me = json(call(HttpMethod.GET, "/api/v1/me/export", null, office).andExpect(status().isOk()));
        assertThat(me.get("henkilo").get("rooli").asText()).isEqualTo("OFFICE");
        assertThat(me.has("tunnit")).isTrue();
    }

    @Test
    void ownerDeletesCompanyWithConfirmation() throws Exception {
        String[] a = signUp();
        call(HttpMethod.POST, "/api/v1/admin/company/delete", Map.of("confirmName", "Väärä Oy"), a[0]).andExpect(status().isBadRequest());
        JsonNode done = json(call(HttpMethod.POST, "/api/v1/admin/company/delete", Map.of("confirmName", "Tietosuoja " + a[1] + " Oy"), a[0])
            .andExpect(status().isOk()));
        assertThat(done.get("deleted").asBoolean()).isTrue();
        // The company is gone at once: its session no longer works and login is refused.
        assertThat(call(HttpMethod.GET, "/api/v1/customers", null, a[0]).andReturn().getResponse().getStatus()).isIn(401, 403);
        assertThat(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("email", a[2], "password", "salasana-123")))).andReturn().getResponse().getStatus()).isNotEqualTo(200);
    }

    /** Returns token, unique part, email. */
    private String[] signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        String email = "tietosuoja-" + u + "@example.fi";
        String token = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Tietosuoja " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", email, "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
        return new String[] {token, u, email};
    }

    private String invite(String owner, String role) throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode invite = json(call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "toimisto-" + u + "@example.fi",
            "firstName", "Toimi", "lastName", "Sto", "role", role), owner).andExpect(status().isCreated()));
        String token = invite.get("link").asText().replaceAll(".*token=", "");
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/invites/accept").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
    }

    private static Map<String, String> unzip(byte[] zip) throws Exception {
        Map<String, String> files = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) files.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return files;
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
