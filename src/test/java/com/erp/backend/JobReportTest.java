package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;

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

/** Job report: period, rounding, prices only when asked, sub-jobs, sign-offs, office only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class JobReportTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void reportForAPeriodWithRoundingAndOptionalPrices() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Raporttityö", "clientName", "Asiakas Oy"), owner)).get("id").asLong();
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        // 08:00–10:10 = 2 h 10 min; rounded to 15 min -> 2,25 h.
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-08-07",
            "startTime", "08:00", "endTime", "10:10", "breakMinutes", 0), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-09-01",
            "startTime", "08:00", "endTime", "09:00", "breakMinutes", 0), owner).andExpect(status().isOk());
        long sub = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/sub-jobs", Map.of("name", "Alatyö"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", sub, "workTypeId", workType, "workDate", "2028-08-08",
            "startTime", "12:00", "endTime", "13:00", "breakMinutes", 0), owner).andExpect(status().isOk());

        String base = "/api/v1/projects/" + job + "/report?from=2028-08-01&to=2028-08-31";
        call(HttpMethod.GET, base, null, tech).andExpect(status().isForbidden());
        call(HttpMethod.GET, base + "&rounding=7", null, owner).andExpect(status().isBadRequest());

        JsonNode plain = json(call(HttpMethod.GET, base + "&rounding=15", null, owner).andExpect(status().isOk()));
        assertThat(plain.get("hours").size()).isEqualTo(1);
        assertThat(plain.get("hours").get(0).get("hours").decimalValue()).isEqualByComparingTo("2.25");
        assertThat(plain.get("hours").get(0).get("weekday").asText()).isEqualTo("ma");
        assertThat(plain.get("hours").get(0).get("salePrice").isNull()).isTrue();
        assertThat(plain.get("totals").get("hoursSale").isNull()).isTrue();

        JsonNode withSubs = json(call(HttpMethod.GET, base + "&rounding=15&subJobs=true&salePrices=true", null, owner).andExpect(status().isOk()));
        assertThat(withSubs.get("hours").size()).isEqualTo(2);
        assertThat(withSubs.get("totals").get("hours").decimalValue()).isEqualByComparingTo("3.25");
        assertThat(withSubs.get("totals").get("hoursSale").decimalValue()).isGreaterThan(BigDecimal.ZERO);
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
