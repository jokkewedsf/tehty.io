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

/** Kirjanpitäjä: a free read-only user who fetches the period's sales and purchase invoices as CSV. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class BookkeeperTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void bookkeeperReadsTheAccountingMaterialForFree() throws Exception {
        String owner = signUp();
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), owner).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Kirjat Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "paymentTermDays", 14), owner).andExpect(status().isOk());
        int usersBefore = json(call(HttpMethod.GET, "/api/v1/billing", null, owner)).get("users").asInt();
        String bookkeeper = invite(owner, "READ_ONLY");
        assertThat(json(call(HttpMethod.GET, "/api/v1/billing", null, owner)).get("users").asInt()).isEqualTo(usersBefore);

        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Asiakas; Oy", "email", "a@example.fi"), owner)).get("id").asLong();
        long id = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner).andExpect(status().isOk())).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "LABOUR", "description", "Työ", "quantity", 1, "unitPrice", 100), owner).andExpect(status().isOk());
        JsonNode sale = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/finish", null, owner).andExpect(status().isOk()));
        long draft = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner)).get("id").asLong();
        Map<String, Object> purchase = new HashMap<>();
        purchase.put("supplierName", "=Tukku");
        purchase.put("invoiceNumber", "T-1");
        purchase.put("invoiceDate", LocalDate.now().toString());
        purchase.put("netAmount", 40);
        purchase.put("vatAmount", 10.2);
        call(HttpMethod.POST, "/api/v1/purchase-invoices", purchase, owner).andExpect(status().isCreated());

        String from = LocalDate.now().minusDays(1).toString();
        String to = LocalDate.now().plusDays(1).toString();
        var response = call(HttpMethod.GET, "/api/v1/exports/accounting.csv?from=" + from + "&to=" + to, null, bookkeeper)
            .andExpect(status().isOk()).andReturn().getResponse();
        String csv = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getHeader("X-Rows")).isEqualTo("2");
        assertThat(csv).startsWith("\uFEFFLaji;Päivä;Numero").contains("MYYNTI;").contains(sale.get("number").asText())
            .contains("\"Asiakas; Oy\"").contains("100,00").contains("OSTO;").contains("'=Tukku").contains("50,20");
        // The draft is not exported: X-Rows above counts only the finished sale and the purchase.
        assertThat(csv.lines().count()).isEqualTo(3);

        // The bookkeeper changes nothing.
        call(HttpMethod.POST, "/api/v1/purchase-invoices", purchase, bookkeeper).andExpect(status().isForbidden());
        call(HttpMethod.GET, "/api/v1/exports/accounting.csv?from=" + to + "&to=" + from, null, owner).andExpect(status().isBadRequest());
    }

    private String invite(String owner, String role) throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode invite = json(call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "asentaja-" + u + "@example.fi",
            "firstName", "Asen", "lastName", "Taja", "role", role), owner).andExpect(status().isCreated()));
        String token = invite.get("link").asText().replaceAll(".*token=", "");
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/invites/accept").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kirjat " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kirjat-" + u + "@example.fi", "password", "salasana-123"))))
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
