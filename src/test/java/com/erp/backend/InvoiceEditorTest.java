package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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

/** The invoice editor: drafts with edited rows, discounts, comment rows, rows from jobs, reverse charge, finishing and deleting. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class InvoiceEditorTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void draftFromTwoJobsWithManualRowsBecomesOneInvoice() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        String name = "Lasku " + UUID.randomUUID().toString().substring(0, 6) + " Oy";
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", name, "email", "x@example.fi"), owner)).get("id").asLong();
        long jobA = job(owner, name, "Kohde A");
        long jobB = job(owner, name, "Kohde B");
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        for (long job : new long[] {jobA, jobB}) {
            call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-07-03",
                "startTime", "08:00", "endTime", "10:00", "breakMinutes", 0), owner).andExpect(status().isOk());
        }

        call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), tech).andExpect(status().isForbidden());
        JsonNode draft = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer, "projectId", jobA), owner).andExpect(status().isOk()));
        long id = draft.get("id").asLong();
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("number").asText()).startsWith("LUONNOS-");
        assertThat(draft.get("lines").size()).isGreaterThan(0);
        // The job's hours are reserved: the job is no longer "to invoice" and can't be added twice.
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/jobs/" + jobA, null, owner).andExpect(status().isConflict());
        draft = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/jobs/" + jobB, null, owner).andExpect(status().isOk()));
        assertThat(draft.get("lines").toString()).contains("Kohde B");

        Map<String, Object> row = new HashMap<>(Map.of("kind", "MATERIAL", "productCode", "AL-100", "description", "Asennustarvikkeet",
            "quantity", 2, "unit", "kpl", "unitPrice", 50, "discountPercent", 10));
        draft = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", row, owner).andExpect(status().isOk()));
        JsonNode material = last(draft);
        assertThat(material.get("amount").decimalValue()).isEqualByComparingTo("90.00");
        assertThat(material.get("productCode").asText()).isEqualTo("AL-100");
        draft = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "COMMENT", "description", "Työt tehty sovitusti."), owner));
        assertThat(last(draft).get("amount").decimalValue()).isEqualByComparingTo("0");
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "MATERIAL", "description", "x", "quantity", 1, "unitPrice", 1, "discountPercent", 150), owner)
            .andExpect(status().isBadRequest());

        // A job row can't be removed alone; a manual row can.
        long jobRow = draft.get("lines").get(0).get("kind").asText().equals("COMMENT") ? draft.get("lines").get(1).get("id").asLong() : draft.get("lines").get(0).get("id").asLong();
        call(HttpMethod.DELETE, "/api/v1/invoices/" + id + "/lines/" + jobRow, null, owner).andExpect(status().isConflict());

        // Reverse charge: no VAT.
        BigSubtotal before = new BigSubtotal(draft);
        draft = json(call(HttpMethod.PUT, "/api/v1/invoices/" + id + "/draft", Map.of("vatMode", "REVERSE_CHARGE", "buyerReference", "Tilaus 42"), owner).andExpect(status().isOk()));
        assertThat(draft.get("vat").decimalValue()).isEqualByComparingTo("0");
        assertThat(draft.get("total").decimalValue()).isEqualByComparingTo(before.subtotal);
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/mark-paid", null, owner).andExpect(status().isConflict());

        JsonNode done = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/finish", null, owner).andExpect(status().isOk()));
        assertThat(done.get("number").asText()).matches("L-\\d+");
        assertThat(done.get("reference").asText()).isNotBlank();
        assertThat(done.get("buyerReference").asText()).isEqualTo("Tilaus 42");
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", row, owner).andExpect(status().isConflict());
        call(HttpMethod.DELETE, "/api/v1/invoices/" + id, null, owner).andExpect(status().isConflict());
    }

    @Test
    void deletingADraftReturnsJobRowsToBeInvoiced() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String name = "Poisto " + UUID.randomUUID().toString().substring(0, 6) + " Oy";
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", name), owner)).get("id").asLong();
        long job = job(owner, name, "Kohde");
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-07-04",
            "startTime", "08:00", "endTime", "09:00", "breakMinutes", 0), owner).andExpect(status().isOk());
        long id = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer, "projectId", job), owner)).get("id").asLong();
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects/to-invoice", null, owner)).toString()).doesNotContain(String.valueOf(job) + "]").doesNotContain("," + job + ",");
        call(HttpMethod.DELETE, "/api/v1/invoices/" + id, null, owner).andExpect(status().isNoContent());
        boolean listed = false;
        for (JsonNode n : json(call(HttpMethod.GET, "/api/v1/projects/to-invoice", null, owner))) listed |= n.asLong() == job;
        assertThat(listed).isTrue();
    }

    private record BigSubtotal(java.math.BigDecimal subtotal) {
        BigSubtotal(JsonNode draft) {
            this(draft.get("subtotal").decimalValue());
        }
    }

    private long job(String owner, String client, String name) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", client), owner)).get("id").asLong();
    }

    private static JsonNode last(JsonNode draft) {
        return draft.get("lines").get(draft.get("lines").size() - 1);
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
