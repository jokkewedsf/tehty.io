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
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Työehtosopimus: the company picks an agreement, supplements and holidays follow, payroll gets the supplement rows. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class AgreementTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void agreementTurnsApprovedHoursIntoSupplementsHolidaysAndPayrollRows() throws Exception {
        String owner = signUp();
        ObjectNode settings = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner).andExpect(status().isOk()));
        assertThat(settings.get("agreement").get("template").asText()).isEqualTo("NONE");
        call(HttpMethod.GET, "/api/v1/workforce/supplements?from=2028-05-01&to=2028-05-31", null, owner).andExpect(status().isConflict());

        ObjectNode agreement = (ObjectNode) settings.get("agreement");
        agreement.put("template", "SOMETHING");
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        agreement.put("template", "CONSTRUCTION");
        agreement.put("eveningEuro", 1.5);
        agreement.put("nightEuro", 3);
        agreement.put("overtimeFirstPercent", 400);
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        agreement.put("overtimeFirstPercent", 50);
        agreement.set("payrollCodes", JSON.valueToTree(Map.of("OT1", "1050", "NIGHT", "1300")));
        JsonNode saved = json(call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk()));
        assertThat(saved.get("agreement").get("template").asText()).isEqualTo("CONSTRUCTION");

        // Tuesday 2.5.2028 05:00–17:00 (12 h, one hour of night work) and Sunday 7.5.2028 10:00–14:00.
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "TES " + UUID.randomUUID().toString().substring(0, 6), "clientName", "X"), owner)).get("id").asLong();
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        long tuesday = json(call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-05-02",
            "startTime", "05:00", "endTime", "17:00", "breakMinutes", 0), owner).andExpect(status().isOk())).get("id").asLong();
        long sunday = json(call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-05-07",
            "startTime", "10:00", "endTime", "14:00", "breakMinutes", 0), owner).andExpect(status().isOk())).get("id").asLong();
        // Only approved hours count.
        assertThat(json(call(HttpMethod.GET, "/api/v1/workforce/supplements?from=2028-05-01&to=2028-05-31", null, owner).andExpect(status().isOk())).size()).isZero();
        call(HttpMethod.POST, "/api/v1/timesheets/approve", Map.of("ids", List.of(tuesday, sunday)), owner).andExpect(status().isOk());

        JsonNode row = json(call(HttpMethod.GET, "/api/v1/workforce/supplements?from=2028-05-01&to=2028-05-31", null, owner).andExpect(status().isOk())).get(0);
        assertThat(row.get("hours").decimalValue()).isEqualByComparingTo("16");
        assertThat(row.get("ot1").decimalValue()).isEqualByComparingTo("2");
        assertThat(row.get("ot2").decimalValue()).isEqualByComparingTo("2");
        assertThat(row.get("night").decimalValue()).isEqualByComparingTo("1");
        assertThat(row.get("nightEuro").decimalValue()).isEqualByComparingTo("3");
        assertThat(row.get("sunday").decimalValue()).isEqualByComparingTo("4");

        call(HttpMethod.PUT, "/api/v1/integrations/tikon", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        String csv = new String(call(HttpMethod.POST, "/api/v1/integrations/tikon/payroll.csv?from=2028-05-01&to=2028-05-31", null, owner)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).contains("2.5.2028;2,00;1050;Ylityö 50 %", "2.5.2028;2,00;OT2;Ylityö 100 %", "2.5.2028;1,00;1300;Yötyölisä;;;;3,00",
            "7.5.2028;4,00;SUNDAY;Sunnuntai- ja pyhätyö 100 %");
        // No evening hours, and a supplement worth 0 € (Saturday) is left out.
        assertThat(csv).doesNotContain("Iltatyölisä", "Lauantailisä");

        // Holidays: a year of employment by 31 March gives 2.5 days a month.
        long me = json(call(HttpMethod.GET, "/api/v1/workforce/pay", null, owner)).get(0).get("userId").asLong();
        Map<String, Object> pay = new HashMap<>(Map.of("dailyHours", 8, "employmentStart", "2020-01-15"));
        JsonNode payView = json(call(HttpMethod.PUT, "/api/v1/workforce/pay/" + me, pay, owner).andExpect(status().isOk()));
        assertThat(payView.get("employmentStart").asText()).isEqualTo("2020-01-15");
        JsonNode holidays = json(call(HttpMethod.GET, "/api/v1/workforce/holidays?asOf=2028-06-30", null, owner).andExpect(status().isOk())).get(0);
        assertThat(holidays.get("perMonth").decimalValue()).isEqualByComparingTo("2.5");
        assertThat(holidays.get("currentYearStart").asText()).isEqualTo("2028-04-01");
        assertThat(holidays.get("previousYearEnd").asText()).isEqualTo("2028-03-31");
        // May has 2 days and 16 hours: not a full month yet.
        assertThat(holidays.get("currentFullMonths").asInt()).isZero();
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Tes " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "tes-" + u + "@example.fi", "password", "salasana-123"))))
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
