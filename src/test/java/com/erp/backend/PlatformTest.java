package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.platform.PlatformService;
import com.erp.backend.tenancy.TenantScope;

/** Platform administration: companies, their status, support logins and permanent deletion. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PlatformTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "salasana-123";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformService platform;

    @Test
    void onlyPlatformAdminsReachThePlatformApi() throws Exception {
        call(HttpMethod.GET, "/api/v1/platform/tenants", null, admin()).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.slug == 'demo')].usage.users").exists());
        call(HttpMethod.GET, "/api/v1/platform/tenants", null, TestAuth.login(mockMvc, "field@demo.local", "field123"))
            .andExpect(status().isForbidden());
        Company other = signUp();
        call(HttpMethod.GET, "/api/v1/platform/tenants", null, other.token()).andExpect(status().isForbidden());
        call(HttpMethod.GET, "/api/v1/auth/me", null, admin()).andExpect(jsonPath("$.platformAdmin").value(true));
        call(HttpMethod.GET, "/api/v1/auth/me", null, other.token()).andExpect(jsonPath("$.platformAdmin").value(false));
    }

    @Test
    void createsACustomerWhoseOwnerIsInvited() throws Exception {
        String unique = unique();
        String body = JSON.writeValueAsString(Map.of("companyName", "Asiakas " + unique + " Oy", "businessId", "0112038-9",
            "ownerFirstName", "Anna", "ownerLastName", "Asiakas", "ownerEmail", "anna-" + unique + "@example.fi"));
        JsonNode created = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/platform/tenants")
                .header("Authorization", "Bearer " + admin()).header("Idempotency-Key", unique)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()));
        assertThat(created.get("inviteLink").asText()).contains("/kutsu/?token=");
        mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/platform/tenants")
                .header("Authorization", "Bearer " + admin()).header("Idempotency-Key", unique)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            // A repeat is answered with the first response, replayed (IdempotencyFilter).
            .andExpect(status().isCreated()).andExpect(header().string("Idempotent-Replay", "true"))
            .andExpect(jsonPath("$.tenantId").value(created.get("tenantId").asLong()));

        JsonNode detail = json(call(HttpMethod.GET, "/api/v1/platform/tenants/" + created.get("tenantId").asLong(), null, admin()));
        assertThat(detail.at("/tenant/status").asText()).isEqualTo("ACTIVE");
        assertThat(detail.at("/tenant/plan").asText()).isEqualTo("TRIAL");
        assertThat(detail.at("/tenant/trialEndsAt").isNull()).isFalse();
    }

    @Test
    void aSuspendedCompanyIsLockedOutUntilResumed() throws Exception {
        Company company = signUp();
        String path = "/api/v1/platform/tenants/" + company.id();
        call(HttpMethod.POST, path + "/suspend", Map.of("reason", ""), admin()).andExpect(status().isBadRequest());
        call(HttpMethod.POST, path + "/suspend", Map.of("reason", "Laskut maksamatta"), admin())
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUSPENDED"));

        call(HttpMethod.GET, "/api/v1/customers", null, company.token()).andExpect(status().isUnauthorized());
        login(company.email()).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value("Yrityksen tili on jäädytetty. Ota yhteyttä Kentän tukeen."));

        call(HttpMethod.POST, path + "/resume", null, admin()).andExpect(jsonPath("$.status").value("ACTIVE"));
        login(company.email()).andExpect(status().isOk());

        // The company sees what was done to it in its own audit log.
        String owner = json(login(company.email())).get("token").asText();
        String log = json(call(HttpMethod.GET, "/api/v1/admin/audit-log", null, owner)).toString();
        assertThat(log).contains("platform.tenant_suspended", "Laskut maksamatta", "platform.tenant_resumed");
    }

    @Test
    void aDeletedCompanyDisappearsAndCanBeRestored() throws Exception {
        Company company = signUp();
        String path = "/api/v1/platform/tenants/" + company.id();
        call(HttpMethod.POST, path + "/delete", Map.of("confirmName", "väärä nimi"), admin()).andExpect(status().isBadRequest());
        call(HttpMethod.POST, path + "/delete", Map.of("confirmName", company.name()), admin())
            .andExpect(jsonPath("$.status").value("DELETED")).andExpect(jsonPath("$.purgeAfter").exists());
        login(company.email()).andExpect(status().isUnauthorized());

        call(HttpMethod.POST, path + "/restore", null, admin()).andExpect(jsonPath("$.status").value("ACTIVE"));
        login(company.email()).andExpect(status().isOk());
    }

    @Test
    void supportLoginsActAsTheUserAndAreAudited() throws Exception {
        Company company = signUp();
        String path = "/api/v1/platform/tenants/" + company.id() + "/impersonate";
        call(HttpMethod.POST, path, Map.of("reason", " "), admin()).andExpect(status().isBadRequest());
        JsonNode login = json(call(HttpMethod.POST, path, Map.of("reason", "Asiakas pyysi apua laskun kanssa"), admin()));
        String token = login.get("token").asText();
        assertThat(login.get("email").asText()).isEqualTo(company.email());

        call(HttpMethod.GET, "/api/v1/auth/me", null, token)
            .andExpect(jsonPath("$.email").value(company.email()))
            .andExpect(jsonPath("$.impersonatedBy").value("admin@demo.local"))
            .andExpect(jsonPath("$.platformAdmin").value(false));
        call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Tuen lisäämä Oy", "type", "COMPANY"), token)
            .andExpect(status().is2xxSuccessful());
        // A support login carries no platform rights of its own.
        call(HttpMethod.GET, "/api/v1/platform/tenants", null, token).andExpect(status().isForbidden());

        JsonNode log = json(call(HttpMethod.GET, "/api/v1/admin/audit-log", null, token));
        assertThat(log.toString()).contains("platform.impersonation_started", "Asiakas pyysi apua laskun kanssa");
        // Each change made with it is in the log too, under the admin's name.
        assertThat(log.toString()).contains("support.request", "POST /api/customers → 200");
        String platformLog = json(call(HttpMethod.GET, "/api/v1/platform/audit", null, admin())).toString();
        assertThat(platformLog).contains("Tukikirjautuminen käyttäjänä " + company.email());

        // Suspending the company ends the support login too.
        call(HttpMethod.POST, "/api/v1/platform/tenants/" + company.id() + "/suspend", Map.of("reason", "Testi"), admin());
        call(HttpMethod.GET, "/api/v1/customers", null, token).andExpect(status().isUnauthorized());
    }

    @Test
    void purgingRemovesEveryRowOfTheCompanyAndNothingElse() throws Exception {
        Company company = signUp();
        String token = company.token();
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Poistettava Asiakas", "type", "PRIVATE"), token)).get("id").asLong();
        long project = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Poistettava työ", "clientName", "Poistettava Asiakas"), token)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/projects/" + project + "/budget-lines",
            Map.of("code", "1610", "name", "Työ", "costType", "LABOUR", "budgetAmount", 500), token).andExpect(status().is2xxSuccessful());
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, token)).get(0).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", project, "workTypeId", workType, "workDate", "2026-12-01",
            "startTime", "08:00", "endTime", "12:00", "breakMinutes", 0, "description", "Testi"), token).andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/quotes/calculate", Map.of("customerId", customer, "title", "Tarjous", "laborHours", 2), token)
            .andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/tasks", Map.of("projectId", project, "title", "Tehtävä", "dueDate", "2026-12-31",
            "priority", "NORMAL", "status", "NOT_STARTED"), token).andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/projects/" + project + "/extra-works", Map.of("title", "Lisätyö", "amount", 100), token)
            .andExpect(status().is2xxSuccessful());
        call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "kutsu-" + unique() + "@example.fi", "firstName", "K",
            "lastName", "K", "role", "TECHNICIAN"), token).andExpect(status().isCreated());
        call(HttpMethod.PUT, "/api/v1/admin/address", Map.of("slug", "poisto-" + unique()), token).andExpect(status().isOk());

        long demoCustomersBefore = count("customers", demoId());
        String path = "/api/v1/platform/tenants/" + company.id();
        call(HttpMethod.POST, path + "/purge", Map.of("confirmName", company.name()), admin()).andExpect(status().isConflict());
        call(HttpMethod.POST, path + "/delete", Map.of("confirmName", company.name()), admin()).andExpect(status().isOk());
        call(HttpMethod.POST, path + "/purge", Map.of("confirmName", company.name()), admin()).andExpect(status().isOk());

        List<String> tables = TenantScope.asSystem(() -> jdbc.queryForList(
            "select lower(table_name) from information_schema.columns where lower(column_name) = 'tenant_id' "
                + "and lower(table_schema) = lower(current_schema())", String.class));
        for (String table : tables) {
            if (table.equals("audit_log")) continue;
            assertThat(count(table, company.id())).as(table).isZero();
        }
        assertThat(count("audit_log", company.id())).isZero();
        assertThat(TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from tenants where id = ?", Long.class, company.id()))).isZero();
        assertThat(count("customers", demoId())).isEqualTo(demoCustomersBefore);
        assertThat(json(call(HttpMethod.GET, "/api/v1/platform/audit", null, admin())).toString()).contains("platform.tenant_purged");
    }

    @Test
    void companiesDeletedLongerAgoThanTheRestoreWindowArePurgedAutomatically() throws Exception {
        Company company = signUp();
        call(HttpMethod.POST, "/api/v1/platform/tenants/" + company.id() + "/delete", Map.of("confirmName", company.name()), admin());
        TenantScope.asSystem(() -> jdbc.update("update tenants set deleted_at = ? where id = ?",
            java.sql.Timestamp.from(java.time.Instant.now().minus(java.time.Duration.ofDays(31))), company.id()));
        assertThat(platform.purgeExpired()).isGreaterThanOrEqualTo(1);
        assertThat(TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from tenants where id = ?", Long.class, company.id()))).isZero();
    }

    record Company(long id, String name, String email, String token) {
    }

    private Company signUp() throws Exception {
        String unique = unique();
        String name = "Alusta " + unique + " Oy";
        String email = "alusta-" + unique + "@example.fi";
        JsonNode session = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", name, "businessId", "0112038-9", "firstName", "Aa",
                    "lastName", "Bb", "email", email, "password", PASSWORD))))
            .andExpect(status().isCreated()));
        return new Company(session.get("tenantId").asLong(), name, email, session.get("token").asText());
    }

    private String admin() {
        return TestAuth.login(mockMvc, "admin@demo.local", "admin123");
    }

    private long demoId() {
        return TenantScope.asSystem(() -> jdbc.queryForObject("select id from tenants where subdomain = 'demo'", Long.class));
    }

    private long count(String table, long tenantId) {
        return TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from " + table + " where tenant_id = ?", Long.class, tenantId));
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD))));
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
