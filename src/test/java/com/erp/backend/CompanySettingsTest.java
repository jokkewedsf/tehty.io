package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Company settings: defaults, owner only, validation; invoice defaults, trade names, reminders; API key expiry. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class CompanySettingsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void settingsShapeInvoicesAndReminders() throws Exception {
        String owner = signUp();
        JsonNode defaults = json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner).andExpect(status().isOk()));
        assertThat(defaults.get("invoicing").get("lateInterest").decimalValue()).isEqualByComparingTo("8");
        assertThat(defaults.get("calendar").get("categories").size()).isEqualTo(4);

        ObjectNode changed = (ObjectNode) defaults.deepCopy();
        ((ObjectNode) changed.get("invoicing")).put("secondIban", "FI00 1234");
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", changed, owner).andExpect(status().isBadRequest());
        ((ObjectNode) changed.get("invoicing")).put("secondIban", "FI21 1234 5600 0007 85").put("lateInterest", 11.5)
            .set("tradeNames", JSON.valueToTree(List.of("Kattomestarit")));
        JsonNode saved = json(call(HttpMethod.PUT, "/api/v1/admin/company/settings", changed, owner).andExpect(status().isOk()));
        assertThat(saved.get("invoicing").get("secondIban").asText()).isEqualTo("FI2112345600000785");

        // Invoices get the late interest; a draft can use the trade name.
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Asetus Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "bic", "NDEAFIHH", "streetAddress", "Katu 1", "postalCode", "00100", "city", "Helsinki", "paymentTermDays", 14), owner).andExpect(status().isOk());
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Maksaja Oy", "email", "maksaja@example.fi"), owner)).get("id").asLong();
        long draft = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner).andExpect(status().isOk())).get("id").asLong();
        call(HttpMethod.PUT, "/api/v1/invoices/" + draft + "/draft", Map.of("tradeName", "Joku Muu"), owner).andExpect(status().isBadRequest());
        JsonNode named = json(call(HttpMethod.PUT, "/api/v1/invoices/" + draft + "/draft", Map.of("tradeName", "Kattomestarit"), owner).andExpect(status().isOk()));
        assertThat(named.get("sellerName").asText()).isEqualTo("Kattomestarit (Asetus Oy)");
        assertThat(named.get("lateInterest").decimalValue()).isEqualByComparingTo("11.5");
        call(HttpMethod.POST, "/api/v1/invoices/" + draft + "/lines", Map.of("kind", "LABOUR", "description", "Työ", "quantity", 2, "unitPrice", 50), owner);
        call(HttpMethod.POST, "/api/v1/invoices/" + draft + "/finish", null, owner).andExpect(status().isOk());

        // A reminder only for an overdue invoice.
        call(HttpMethod.POST, "/api/v1/invoices/" + draft + "/reminder", null, owner).andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/v1/invoices/" + draft, Map.of("dueDate", LocalDate.now().minusDays(3).toString()), owner).andExpect(status().isOk());
        JsonNode reminded = json(call(HttpMethod.POST, "/api/v1/invoices/" + draft + "/reminder", null, owner).andExpect(status().isOk()));
        assertThat(reminded.get("remindedAt").isNull()).isFalse();
    }

    @Test
    void onlyTheOwnerChangesSettingsAndKeysCanExpire() throws Exception {
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode read = json(call(HttpMethod.GET, "/api/v1/company/settings", null, tech).andExpect(status().isOk()));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", read, tech).andExpect(status().isForbidden());

        String owner = signUp();
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Vanha", "access", "READ", "expiresOn", LocalDate.now().toString()), owner)
            .andExpect(status().isBadRequest());
        JsonNode key = json(call(HttpMethod.POST, "/api/v1/developer/keys", Map.of("name", "Kuukausi", "access", "READ",
            "expiresOn", LocalDate.now().plusDays(30).toString()), owner).andExpect(status().isOk()));
        assertThat(key.get("key").get("expiresAt").isNull()).isFalse();
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/projects").header("X-Api-Key", key.get("secret").asText())).andExpect(status().isOk());
    }

    @Test
    void timeRulesDivisionsAndCategoriesApply() throws Exception {
        String owner = signUp();
        ObjectNode s = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        ((ObjectNode) s.get("time")).put("roundingMinutes", 15).put("autoLunch", true).put("lunchMinutes", 30).put("preventOverlap", true).put("requireDescription", true);
        ((ObjectNode) s.get("jobs")).set("divisions", JSON.valueToTree(List.of("Taloyhtiöt", "Yksityisasiakkaat")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", s, owner).andExpect(status().isOk());

        call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Väärä", "clientName", "X", "division", "Ei ole"), owner).andExpect(status().isBadRequest());
        JsonNode job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Toimialatyö", "clientName", "X", "division", "Taloyhtiöt", "category", "Asennustyö"), owner)
            .andExpect(status().isOk()));
        assertThat(job.get("division").asText()).isEqualTo("Taloyhtiöt");
        assertThat(job.get("category").asText()).isEqualTo("Asennustyö");
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        Map<String, Object> day = new java.util.HashMap<>(Map.of("projectId", job.get("id").asLong(), "workTypeId", workType, "workDate", "2028-10-02",
            "startTime", "07:00", "endTime", "15:10", "breakMinutes", 0));
        call(HttpMethod.POST, "/api/v1/timesheets", day, owner).andExpect(status().isBadRequest());
        day.put("description", "Asennus");
        // 8 h 10 min, lunch 30 min added automatically -> 7 h 40 min, rounded to 15 min -> 7,75 h.
        JsonNode entry = json(call(HttpMethod.POST, "/api/v1/timesheets", day, owner).andExpect(status().isOk()));
        assertThat(entry.get("totalHours").decimalValue()).isEqualByComparingTo("7.75");
        day.put("startTime", "14:00");
        day.put("endTime", "16:00");
        call(HttpMethod.POST, "/api/v1/timesheets", day, owner).andExpect(status().isBadRequest());
    }

    @Test
    void hiddenStatusesAreNotListedForFieldWorkers() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode original = json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        try {
            long done = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Piilotettu valmis työ", "clientName", "X", "status", "CANCELLED"), owner)).get("id").asLong();
            ObjectNode s = original.deepCopy();
            ((ObjectNode) s.get("jobs")).set("hiddenFromTechnicians", JSON.valueToTree(List.of("CANCELLED")));
            ((ObjectNode) s.get("jobs")).set("statusLabels", JSON.valueToTree(Map.of("ACTIVE", "Työn alla")));
            call(HttpMethod.PUT, "/api/v1/admin/company/settings", s, owner).andExpect(status().isOk());
            assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, tech)).toString()).doesNotContain("\"id\":" + done + ",");
            assertThat(json(call(HttpMethod.GET, "/api/v1/projects", null, owner)).toString()).contains("\"id\":" + done + ",");
            ((ObjectNode) s.get("jobs")).set("hiddenFromTechnicians", JSON.valueToTree(List.of("NOPE")));
            call(HttpMethod.PUT, "/api/v1/admin/company/settings", s, owner).andExpect(status().isBadRequest());
        } finally {
            call(HttpMethod.PUT, "/api/v1/admin/company/settings", original, owner).andExpect(status().isOk());
        }
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Asetus " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "asetus-" + u + "@example.fi", "password", "salasana-123"))))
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
