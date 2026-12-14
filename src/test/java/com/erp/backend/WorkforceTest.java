package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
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

/** Absences, expense claims, hour balance, pay details and how they reach profitability and payroll. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class WorkforceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void fieldWorkersAskOfficeApprovesAndPayrollGetsEverything() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode pay = json(call(HttpMethod.GET, "/api/v1/workforce/pay", null, owner).andExpect(status().isOk()));
        long techId = -1;
        long ownerId = -1;
        for (JsonNode p : pay) {
            if ("field@demo.local".equals(p.get("email").asText())) techId = p.get("userId").asLong();
            if ("admin@demo.local".equals(p.get("email").asText())) ownerId = p.get("userId").asLong();
        }
        call(HttpMethod.GET, "/api/v1/workforce/pay", null, tech).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/workforce/pay/" + techId, Map.of("hourlyWage", 21), tech).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/workforce/pay/" + techId, Map.of("employeeNumber", "P-77", "hourlyWage", 21, "hourlyCost", 33, "dailyHours", 8, "wageGroup", "Tuntipalkka"), owner)
            .andExpect(status().isOk());

        // A field worker's absence and claim wait for approval; they cannot add one for someone else.
        JsonNode sick = json(call(HttpMethod.POST, "/api/v1/workforce/absences",
            Map.of("kind", "SICK", "startDate", "2028-05-02", "endDate", "2028-05-03", "note", "Flunssa"), tech).andExpect(status().isOk()));
        assertThat(sick.get("status").asText()).isEqualTo("PENDING");
        assertThat(sick.get("workdays").asInt()).isEqualTo(2);
        assertThat(sick.get("hours").decimalValue()).isEqualByComparingTo("16");
        call(HttpMethod.POST, "/api/v1/workforce/absences", Map.of("userId", ownerId, "kind", "SICK", "startDate", "2028-05-02", "endDate", "2028-05-02"), tech)
            .andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/workforce/absences", Map.of("kind", "SICK", "startDate", "2028-05-03", "endDate", "2028-05-02"), tech).andExpect(status().isBadRequest());
        Map<String, Object> km = new HashMap<>(Map.of("kind", "KM", "date", "2028-05-04", "quantity", 100));
        call(HttpMethod.POST, "/api/v1/workforce/expenses", km, tech).andExpect(status().isBadRequest());
        km.put("route", "Tampere – Nokia – Tampere");
        JsonNode trip = json(call(HttpMethod.POST, "/api/v1/workforce/expenses", km, tech).andExpect(status().isOk()));
        assertThat(trip.get("amount").decimalValue()).isEqualByComparingTo("52.00");
        call(HttpMethod.POST, "/api/v1/workforce/expenses/" + trip.get("id").asLong() + "/decision", Map.of("approve", true), tech).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/workforce/absences/" + sick.get("id").asLong() + "/decision", Map.of("approve", true), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/workforce/expenses/" + trip.get("id").asLong() + "/decision", Map.of("approve", true), owner).andExpect(status().isOk());
        // Approved rows cannot be removed by the field worker.
        call(HttpMethod.DELETE, "/api/v1/workforce/absences/" + sick.get("id").asLong(), null, tech).andExpect(status().isForbidden());
        // The field worker sees only their own rows.
        JsonNode own = json(call(HttpMethod.GET, "/api/v1/workforce/absences?userId=" + ownerId + "&from=2028-05-01&to=2028-05-31", null, tech));
        for (JsonNode a : own) assertThat(a.get("userId").asLong()).isEqualTo(techId);

        // Balance for the week of 1–5 May 2028: 5 weekdays, 2 sick, 8 h a day -> target 24 h; 6 h logged -> -18 h.
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Saldo " + UUID.randomUUID().toString().substring(0, 6), "clientName", "X"), owner)).get("id").asLong();
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        long hours = json(call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-05-01",
            "startTime", "07:00", "endTime", "13:00", "breakMinutes", 0), tech).andExpect(status().isOk())).get("id").asLong();
        JsonNode balance = json(call(HttpMethod.GET, "/api/v1/workforce/balance?from=2028-05-01&to=2028-05-05", null, tech).andExpect(status().isOk()));
        assertThat(balance.get("workdays").asInt()).isEqualTo(5);
        assertThat(balance.get("absenceDays").asInt()).isEqualTo(2);
        assertThat(balance.get("target").decimalValue()).isEqualByComparingTo("24");
        assertThat(balance.get("balance").decimalValue()).isEqualByComparingTo("-18");
        assertThat(balance.get("expenses").decimalValue()).isEqualByComparingTo("52");

        // Labour cost uses the person's hourly cost: 6 h x 33 € = 198 €.
        String economy = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/economy", null, owner).andExpect(status().isOk())).toString();
        assertThat(economy).contains("198");

        // Payroll: hours, two sick days and the mileage, with the payroll number and wage group.
        call(HttpMethod.POST, "/api/v1/timesheets/approve", Map.of("ids", List.of(hours)), owner).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/integrations/tikon", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        String csv = new String(call(HttpMethod.POST, "/api/v1/integrations/tikon/payroll.csv?from=2028-05-01&to=2028-05-31", null, owner)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).contains("P-77;", "1.5.2028;6,00;", "2.5.2028;8,00;SICK;Sairauspoissaolo", "3.5.2028;8,00;SICK", "4.5.2028;;KM;Kilometrikorvaus;;Tampere – Nokia – Tampere;100,00;52,00;Tuntipalkka");

        // Expense rates are the owner's to change.
        call(HttpMethod.PUT, "/api/v1/workforce/rates", Map.of("kmRate", 0.55, "dailyFull", 52, "dailyPartial", 25, "meal", 14), tech).andExpect(status().isForbidden());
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
