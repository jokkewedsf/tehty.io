package com.erp.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each test signs up its own company, so the demo data stays untouched. */
@SpringBootTest
@AutoConfigureMockMvc
class ProjectBudgetTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    private String token;
    private long projectId;
    private long workTypeId;
    private long materialId;

    @BeforeEach
    void setUpCompany() throws Exception {
        token = json(send(post("/api/auth/signup"), Map.of(
            "companyName", "Budjetti " + UUID.randomUUID(), "businessId", "0112038-9",
            "firstName", "Olli", "lastName", "Omistaja",
            "email", "olli-" + UUID.randomUUID() + "@example.fi", "password", "salasana-123"))
            .andExpect(status().isCreated())).get("token").asText();
        // Labour costs 30 €/h; the material costs 10 € and sells for 20 €.
        workTypeId = id(send(post("/api/worktypes"), Map.of("name", "Asennus", "code", "AS", "hourlyRate", 60, "costRate", 30)));
        materialId = id(send(post("/api/materials"), Map.of("name", "Vedeneristysmatto", "sku", "VE-1", "category", "Rakennus",
            "purchasePrice", 10, "salesPrice", 20, "vat", 25.5, "stockQuantity", 100, "reorderPoint", 5)));
        projectId = id(send(post("/api/projects"), Map.of("name", "Kylpyhuone", "clientName", "Asiakas", "budget", 3000)));
    }

    @Test
    void reportComparesBudgetWithBookedHoursAndMaterials() throws Exception {
        long labour = line("1610", "Vedeneristystyö", "LABOUR", 1000, 20);
        long material = line("1620", "Materiaalit", "MATERIAL", 200, null);

        hours(labour, "08:00", "12:00");      // 4 h × 30 € = 120 €
        long unbooked = hours(null, "13:00", "15:00"); // 2 h × 30 € = 60 €, not yet booked
        send(post("/api/projects/" + projectId + "/materials"), body("materialId", materialId, "quantity", 3, "budgetLineId", material))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.budgetLineCode").value("1620"));

        send(get("/api/projects/" + projectId + "/cost-report"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].code").value("1610"))
            .andExpect(jsonPath("$.lines[0].actual").value(120.00))
            .andExpect(jsonPath("$.lines[0].actualHours").value(4.00))
            .andExpect(jsonPath("$.lines[0].remaining").value(880.00))
            .andExpect(jsonPath("$.lines[0].usedPercent").value(12))
            .andExpect(jsonPath("$.lines[1].actual").value(30.00))
            .andExpect(jsonPath("$.lines[1].usedPercent").value(15))
            .andExpect(jsonPath("$.unbookedActual").value(60.00))
            .andExpect(jsonPath("$.unbookedHours").value(2.00))
            .andExpect(jsonPath("$.budgetTotal").value(1200.00))
            .andExpect(jsonPath("$.actualTotal").value(210.00))
            .andExpect(jsonPath("$.remainingTotal").value(990.00));

        // Booking the loose hours moves their cost onto the labour line.
        send(put("/api/projects/" + projectId + "/timesheets/" + unbooked + "/budget-line"), body("budgetLineId", labour))
            .andExpect(status().isNoContent());
        send(get("/api/projects/" + projectId + "/cost-report"), null)
            .andExpect(jsonPath("$.lines[0].actual").value(180.00))
            .andExpect(jsonPath("$.unbookedActual").value(0.00));

        // A line with costs on it cannot be deleted; an empty one can.
        send(delete("/api/projects/" + projectId + "/budget-lines/" + labour), null).andExpect(status().isConflict());
        long empty = line("1690", "Yleiskulut", "OTHER", 50, null);
        send(delete("/api/projects/" + projectId + "/budget-lines/" + empty), null).andExpect(status().isNoContent());
    }

    @Test
    void materialCostKeepsThePurchasePriceAtTheTimeOfUse() throws Exception {
        long material = line("1620", "Materiaalit", "MATERIAL", 200, null);
        send(post("/api/projects/" + projectId + "/materials"), body("materialId", materialId, "quantity", 2, "budgetLineId", material))
            .andExpect(status().isOk());
        send(put("/api/materials/" + materialId), body("name", "Vedeneristysmatto", "sku", "VE-1", "category", "Rakennus",
            "purchasePrice", 99, "salesPrice", 120, "vat", 25.5, "stockQuantity", 98, "reorderPoint", 5));
        send(get("/api/projects/" + projectId + "/cost-report"), null)
            .andExpect(jsonPath("$.lines[0].actual").value(20.00));
    }

    @Test
    void bookingsMustStayWithinTheProject() throws Exception {
        long otherProject = id(send(post("/api/projects"), Map.of("name", "Toinen", "clientName", "Asiakas", "budget", 100)));
        long otherLine = json(send(post("/api/projects/" + otherProject + "/budget-lines"),
            body("code", "1000", "name", "Muu", "costType", "OTHER", "budgetAmount", 10))
            .andExpect(status().isCreated())).get("id").asLong();

        send(post("/api/timesheets"), body("projectId", projectId, "workTypeId", workTypeId, "workDate", "2026-12-01",
                "startTime", "08:00", "endTime", "09:00", "budgetLineId", otherLine))
            .andExpect(status().isBadRequest());
        send(post("/api/projects/" + projectId + "/materials"), body("materialId", materialId, "quantity", 1, "budgetLineId", otherLine))
            .andExpect(status().isBadRequest());
    }

    @Test
    void budgetLinesAreValidated() throws Exception {
        send(post("/api/projects/" + projectId + "/budget-lines"), body("code", "1610", "name", "Työ", "costType", "LABOUR", "budgetAmount", -5))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Budjetin on oltava 0 € tai enemmän"));
        send(post("/api/projects/" + projectId + "/budget-lines"), body("code", " ", "name", "Työ", "costType", "LABOUR", "budgetAmount", 5))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Koodi puuttuu"));
        // Hours only make sense on labour lines.
        send(post("/api/projects/" + projectId + "/budget-lines"), body("code", "1620", "name", "Aine", "costType", "MATERIAL", "budgetAmount", 5, "budgetHours", 3))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.budgetHours").doesNotExist());
    }

    @Test
    void fieldWorkersSeeLinesButNotBudgetsAndLogOnlyTheirOwnHours() throws Exception {
        // The demo terrace job has a seeded budget.
        String worker = TestAuth.login(mockMvc, "field@demo.local", "field123");
        String projects = mockMvc.perform(get("/api/projects").header("Authorization", "Bearer " + worker))
            .andReturn().getResponse().getContentAsString();
        long terrace = 0;
        for (JsonNode project : JSON.readTree(projects)) {
            if ("TY-2397".equals(project.get("code").asText())) terrace = project.get("id").asLong();
        }
        assertThat(terrace).isPositive();

        mockMvc.perform(get("/api/projects/" + terrace + "/budget-lines").header("Authorization", "Bearer " + worker))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].code").value("1610"))
            .andExpect(jsonPath("$[0].budgetAmount").doesNotExist());
        mockMvc.perform(get("/api/projects/" + terrace + "/cost-report").header("Authorization", "Bearer " + worker))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/projects/" + terrace + "/budget-lines").header("Authorization", "Bearer " + worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(body("code", "9", "name", "X", "costType", "OTHER", "budgetAmount", 1))))
            .andExpect(status().isForbidden());
    }

    private long line(String code, String name, String type, int amount, Integer hours) throws Exception {
        Map<String, Object> request = body("code", code, "name", name, "costType", type, "budgetAmount", amount);
        if (hours != null) request.put("budgetHours", hours);
        return json(send(post("/api/projects/" + projectId + "/budget-lines"), request).andExpect(status().isCreated())).get("id").asLong();
    }

    private long hours(Long lineId, String start, String end) throws Exception {
        Map<String, Object> request = body("projectId", projectId, "workTypeId", workTypeId, "workDate", "2026-12-01",
            "startTime", start, "endTime", end, "breakMinutes", 0);
        if (lineId != null) request.put("budgetLineId", lineId);
        return json(send(post("/api/timesheets"), request).andExpect(status().isOk())).get("id").asLong();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private long id(ResultActions result) throws Exception {
        return json(result.andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
