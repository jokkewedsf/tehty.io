package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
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

/** Kohderekisteri and huoltosopimukset: sites per customer, recurring visits as jobs and recurring fees as draft invoices. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ServiceContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void contractCreatesVisitsAndFees() throws Exception {
        String owner = signUp();
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "As Oy Koivula", "email", "koivula@example.fi"), owner)
            .andExpect(status().isOk())).get("id").asLong();
        JsonNode site = json(call(HttpMethod.POST, "/api/v1/customers/" + customer + "/sites",
            Map.of("name", "A-rappu, IV-konehuone", "address", "Koivukuja 3", "postalCode", "00100", "city", "Helsinki", "accessInfo", "Avain isännöitsijältä"), owner)
            .andExpect(status().isOk()));
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/sites", Map.of("name", "B", "postalCode", "123"), owner).andExpect(status().isBadRequest());
        assertThat(json(call(HttpMethod.GET, "/api/v1/sites?customerId=" + customer, null, owner)).size()).isEqualTo(1);

        LocalDate today = LocalDate.now(java.time.ZoneId.of("Europe/Helsinki"));
        Map<String, Object> input = new HashMap<>();
        input.put("customerId", customer);
        input.put("siteId", site.get("id").asLong());
        input.put("name", "Ilmanvaihdon kausihuolto");
        input.put("visitIntervalMonths", 6);
        input.put("nextVisitDate", today.plusDays(10).toString());
        input.put("visitBudget", 480);
        input.put("feeAmount", 240);
        input.put("feeIntervalMonths", 12);
        input.put("nextFeeDate", today.toString());
        input.put("feeText", "Huoltosopimus");
        JsonNode contract = json(call(HttpMethod.POST, "/api/v1/contracts", input, owner).andExpect(status().isOk()));
        long id = contract.get("id").asLong();

        // Visit due within the 14-day lead: a job. The fee due today waits until the company has a bank account.
        JsonNode run = json(call(HttpMethod.POST, "/api/v1/contracts/run", null, owner).andExpect(status().isOk()));
        assertThat(run.get("visits").asInt()).isEqualTo(1);
        assertThat(run.get("fees").asInt()).isZero();
        assertThat(run.get("feesWaiting").asInt()).isEqualTo(1);
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Sopimus Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "paymentTermDays", 14), owner).andExpect(status().isOk());
        run = json(call(HttpMethod.POST, "/api/v1/contracts/run", null, owner).andExpect(status().isOk()));
        assertThat(run.get("visits").asInt()).isZero();
        assertThat(run.get("fees").asInt()).isEqualTo(1);
        JsonNode after = json(call(HttpMethod.GET, "/api/v1/contracts", null, owner)).get(0);
        assertThat(after.get("nextVisitDate").asText()).isEqualTo(today.plusDays(10).plusMonths(6).toString());
        assertThat(after.get("nextFeeDate").asText()).isEqualTo(today.plusMonths(12).toString());

        JsonNode job = json(call(HttpMethod.GET, "/api/v1/projects/" + after.get("lastVisitProjectId").asLong(), null, owner).andExpect(status().isOk()));
        assertThat(job.get("name").asText()).startsWith("Ilmanvaihdon kausihuolto");
        assertThat(job.get("siteAddress").asText()).isEqualTo("Koivukuja 3, 00100 Helsinki");
        assertThat(job.get("contractId").asLong()).isEqualTo(id);
        assertThat(job.get("siteId").asLong()).isEqualTo(site.get("id").asLong());
        assertThat(job.get("budget").decimalValue()).isEqualByComparingTo("480");

        JsonNode invoice = json(call(HttpMethod.GET, "/api/v1/invoices/" + after.get("lastFeeInvoiceId").asLong(), null, owner).andExpect(status().isOk()));
        assertThat(invoice.get("status").asText()).isEqualTo("DRAFT");
        assertThat(invoice.toString()).contains("Huoltosopimus");

        // Nothing more is due; "Luo nyt" makes the next visit at once.
        assertThat(json(call(HttpMethod.POST, "/api/v1/contracts/run", null, owner)).get("visits").asInt()).isZero();
        JsonNode now = json(call(HttpMethod.POST, "/api/v1/contracts/" + id + "/visit", null, owner).andExpect(status().isOk()));
        assertThat(now.get("code").asText()).isNotBlank();

        // A job made by hand can point at the site; its address fills in.
        JsonNode manual = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Vuotokorjaus", "clientName", "As Oy Koivula", "siteId", site.get("id").asLong()), owner)
            .andExpect(status().isOk()));
        assertThat(manual.get("siteAddress").asText()).isEqualTo("Koivukuja 3, 00100 Helsinki");

        // Contracts need something to repeat.
        input.remove("visitIntervalMonths");
        input.remove("feeIntervalMonths");
        call(HttpMethod.POST, "/api/v1/contracts", input, owner).andExpect(status().isBadRequest());

        // Another company sees neither the site nor the contract.
        String other = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/sites", null, other)).size()).isZero();
        call(HttpMethod.GET, "/api/v1/contracts", null, other).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/contracts", null, other)).size()).isZero();
        call(HttpMethod.POST, "/api/v1/contracts/" + id + "/visit", null, other).andExpect(status().isNotFound());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Sopimus " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "sopimus-" + u + "@example.fi", "password", "salasana-123"))))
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
