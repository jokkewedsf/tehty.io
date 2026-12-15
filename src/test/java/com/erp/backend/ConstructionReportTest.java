package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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

/** Construction site report: own staff from hours, tax numbers, subcontracts, outside workers, checks, CSV, office only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ConstructionReportTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void monthlyReportFromHoursAndSiteDetails() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 6);
        JsonNode signup = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("companyName", "Rakennus " + u + " Oy", "businessId", "0112038-9",
                "firstName", "Risto", "lastName", "Rakentaja", "email", "rakennus-" + u + "@example.fi", "password", "salasana-123")))).andExpect(status().isCreated()));
        String owner = signup.get("token").asText();
        long me = signup.get("userId").asLong();
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Kerrostalo", "clientName", "Asunto Oy Uusi", "siteAddress", "Rakentajantie 1, Vantaa"), owner)).get("id").asLong();
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        for (String day : new String[] {"2028-05-29", "2028-06-02", "2028-06-03"}) {
            call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", day,
                "startTime", "07:00", "endTime", "15:00", "breakMinutes", 30), owner).andExpect(status().isOk());
        }
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-site", null, tech).andExpect(status().isForbidden());

        // Defaults come from the job and the company.
        JsonNode site = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-site", null, owner).andExpect(status().isOk()));
        assertThat(site.get("address").asText()).isEqualTo("Rakentajantie 1, Vantaa");
        assertThat(site.get("mainContractorBusinessId").asText()).isEqualTo("0112038-9");

        Map<String, Object> body = new java.util.HashMap<>(Map.of("siteKey", "TM-" + u, "address", "Rakentajantie 1, Vantaa", "builderName", "Asunto Oy Uusi",
            "builderBusinessId", "2481563-4", "mainContractor", true, "mainContractorName", "Rakennus " + u + " Oy", "mainContractorBusinessId", "0112038-9",
            "totalValue", 850000));
        body.put("contracts", List.of(Map.of("name", "Sähkö Oy", "businessId", "1234567-1", "contractValue", 42000, "start", "2028-04-01",
            "invoicedByMonth", Map.of("2028-06", 12500))));
        body.put("workers", List.of(Map.of("name", "Pekka Putkimies", "taxNumber", "12345", "employerName", "Putki Oy", "employerBusinessId", "2481563-4", "start", "2028-06-10")));
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/construction-site", body, owner).andExpect(status().isBadRequest());
        body.put("workers", List.of(Map.of("name", "Pekka Putkimies", "employerName", "Putki Oy", "employerBusinessId", "2481563-4", "start", "2028-06-10")));
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/construction-site", body, owner).andExpect(status().isOk());

        JsonNode report = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-report?month=2028-06", null, owner).andExpect(status().isOk()));
        assertThat(report.get("dueDate").asText()).isEqualTo("2028-08-05");
        assertThat(report.get("required").asBoolean()).isTrue();
        assertThat(report.get("workers")).hasSize(2);
        JsonNode own = report.get("workers").get(0);
        assertThat(own.get("ownStaff").asBoolean()).isTrue();
        assertThat(own.get("start").asText()).isEqualTo("2028-05-29");
        assertThat(own.get("hoursThisMonth").decimalValue()).isEqualByComparingTo("15");
        assertThat(report.get("contracts").get(0).get("invoicedThisMonth").decimalValue()).isEqualByComparingTo("12500");
        assertThat(report.get("problems").toString()).contains("Risto Rakentaja: veronumero puuttuu").contains("Pekka Putkimies: veronumero puuttuu");

        // Tax number for own staff on the pay page fixes that problem.
        call(HttpMethod.PUT, "/api/v1/workforce/pay/" + me, Map.of("taxNumber", "1000 0000 0001"), owner).andExpect(status().isOk());
        JsonNode again = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-report?month=2028-06", null, owner));
        assertThat(again.get("problems").toString()).doesNotContain("Risto Rakentaja");
        assertThat(again.get("workers").get(0).get("taxNumber").asText()).isEqualTo("100000000001");

        String csv = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/projects/" + job + "/construction-report.csv?month=2028-06").header("Authorization", "Bearer " + owner))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Työmaan tunniste;TM-" + u).contains("Risto Rakentaja;100000000001;").contains("Sähkö Oy;1234567-1;42000,00;").contains("12500,00");

        // A month without work lists no own staff.
        JsonNode empty = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-report?month=2028-03", null, owner));
        assertThat(empty.get("workers")).isEmpty();
        call(HttpMethod.GET, "/api/v1/projects/" + job + "/construction-report?month=kesä", null, owner).andExpect(status().isBadRequest());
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
