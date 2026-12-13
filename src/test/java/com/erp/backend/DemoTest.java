package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.demo.DemoService;
import com.erp.backend.tenancy.TenantScope;

/** Sales demos: created from a template and company info, shared by link, reset, expired. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class DemoTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DemoService demos;

    @Test
    void aDemoLooksLikeTheProspectsCompanyAndOpensFromItsLink() throws Exception {
        JsonNode demo = json(call(HttpMethod.POST, "/api/v1/platform/demos", Map.of(
            "industry", "LVI", "days", 7, "companyName", "Putki Pro Oy", "city", "Lahti",
            "services", List.of("Putkiremontit", "Lämpöpumput"), "sampleCustomers", List.of("As Oy Lahden Lyhty", "Kalle Kuluttaja"),
            "priceLevel", "HIGH"), admin()).andExpect(status().isCreated()));
        long id = demo.get("tenantId").asLong();
        String link = demo.get("shareLink").asText();
        assertThat(demo.get("name").asText()).isEqualTo("Putki Pro Oy (demo)");
        assertThat(link).contains("/demo/?k=");

        JsonNode owner = json(demoLogin(token(link), "OWNER").andExpect(status().isOk()));
        assertThat(owner.get("demo").asBoolean()).isTrue();
        assertThat(owner.get("role").asText()).isEqualTo("OWNER");
        String session = owner.get("token").asText();
        String customers = json(call(HttpMethod.GET, "/api/v1/customers", null, session)).toString();
        assertThat(customers).contains("As Oy Lahden Lyhty", "Kalle Kuluttaja", "Lahti");
        JsonNode workTypes = json(call(HttpMethod.GET, "/api/v1/worktypes", null, session));
        assertThat(workTypes.toString()).contains("Putkiremontit", "Lämpöpumput");
        // HIGH prices: the template's 62 €/h installation rate is 15 % higher.
        assertThat(workTypes.toString()).contains("71.3");
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, session)).size()).isEqualTo(8);
        JsonNode boards = json(call(HttpMethod.GET, "/api/v1/boards", null, session));
        assertThat(boards.get(0).get("name").asText()).isEqualTo("Työt");
        assertThat(boards.get(0).get("cards").asLong()).isEqualTo(8 + 3);
        assertThat(json(call(HttpMethod.GET, "/api/v1/invoices", null, session)).size()).isGreaterThanOrEqualTo(3);

        JsonNode technician = json(demoLogin(token(link), "TECHNICIAN").andExpect(status().isOk()));
        assertThat(technician.get("role").asText()).isEqualTo("TECHNICIAN");
        demoLogin("tuntematon-avain", "OWNER").andExpect(status().isNotFound());

        // A demo never sends email.
        assertThat(count("email_outbox", id)).isZero();
    }

    @Test
    void resetPutsTheDemoBackAndANewLinkReplacesTheOld() throws Exception {
        JsonNode demo = json(call(HttpMethod.POST, "/api/v1/platform/demos", Map.of("industry", "SAHKO"), admin()).andExpect(status().isCreated()));
        String link = demo.get("shareLink").asText();
        String session = json(demoLogin(token(link), "OWNER")).get("token").asText();
        long customersBefore = json(call(HttpMethod.GET, "/api/v1/customers", null, session)).size();
        call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Prospektin oma asiakas", "type", "COMPANY"), session).andExpect(status().is2xxSuccessful());

        JsonNode afterReset = json(call(HttpMethod.POST, "/api/v1/auth/demo-reset", null, session).andExpect(status().isOk()));
        String newSession = afterReset.get("token").asText();
        assertThat(json(call(HttpMethod.GET, "/api/v1/customers", null, newSession)).size()).isEqualTo(customersBefore);
        // The old login belonged to the people the reset replaced.
        call(HttpMethod.GET, "/api/v1/customers", null, session).andExpect(status().isUnauthorized());
        // The share link still works after a reset...
        demoLogin(token(link), "OWNER").andExpect(status().isOk());
        // ...until a new one is made.
        String newLink = json(call(HttpMethod.POST, "/api/v1/platform/demos/" + demo.get("tenantId").asLong() + "/share-link", null, admin()))
            .get("shareLink").asText();
        demoLogin(token(link), "OWNER").andExpect(status().isNotFound());
        demoLogin(token(newLink), "OWNER").andExpect(status().isOk());

        // A real company cannot be reset.
        call(HttpMethod.POST, "/api/v1/auth/demo-reset", null, TestAuth.login(mockMvc, "admin@demo.local", "admin123"))
            .andExpect(status().isConflict());
    }

    @Test
    void anExpiredDemoClosesItsLinkAndIsDeleted() throws Exception {
        JsonNode demo = json(call(HttpMethod.POST, "/api/v1/platform/demos", Map.of("industry", "KIINTEISTO", "days", 1), admin()));
        long id = demo.get("tenantId").asLong();
        TenantScope.asSystem(() -> jdbc.update("update tenants set demo_expires_at = ? where id = ?",
            java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)), id));
        demoLogin(token(demo.get("shareLink").asText()), "OWNER").andExpect(status().isNotFound());
        assertThat(demos.deleteExpired()).isGreaterThanOrEqualTo(1);
        assertThat(TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from tenants where id = ?", Long.class, id))).isZero();
    }

    @Test
    void onlyPlatformAdminsMakeDemos() throws Exception {
        call(HttpMethod.POST, "/api/v1/platform/demos", Map.of("industry", "LVI"), TestAuth.login(mockMvc, "field@demo.local", "field123"))
            .andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/platform/demos", Map.of("industry", "AUTOT"), admin())
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Tuntematon toimiala"));
    }

    private String admin() {
        return TestAuth.login(mockMvc, "admin@demo.local", "admin123");
    }

    private static String token(String link) {
        return link.substring(link.indexOf("?k=") + 3);
    }

    private ResultActions demoLogin(String token, String as) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/demo").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "as", as))));
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private long count(String table, long tenantId) {
        return TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from " + table + " where tenant_id = ?", Long.class, tenantId));
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
