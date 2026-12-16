package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

/** Ostolaskujen maksu: supplier account and reference, approval, the SEPA pain.001 file, and undoing a payment. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PurchasePaymentTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void approvedInvoicesGoToTheBankAsSepaFile() throws Exception {
        String owner = signUp();
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PRO"), owner).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Maksut Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "bic", "NDEAFIHH", "paymentTermDays", 14), owner).andExpect(status().isOk());

        Map<String, Object> invoice = new HashMap<>();
        invoice.put("supplierName", "Tukku & Co");
        invoice.put("invoiceNumber", "T-100");
        invoice.put("invoiceDate", LocalDate.now().toString());
        invoice.put("dueDate", LocalDate.now().plusDays(14).toString());
        invoice.put("netAmount", 100);
        invoice.put("vatAmount", 25.5);
        invoice.put("supplierIban", "FI21 1234 5600 0007 86");
        call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, owner).andExpect(status().isBadRequest());
        invoice.put("supplierIban", "FI21 1234 5600 0007 85");
        invoice.put("paymentReference", "1233");
        call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, owner).andExpect(status().isBadRequest());
        invoice.put("paymentReference", "1232");
        JsonNode first = json(call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, owner).andExpect(status().isCreated()));
        assertThat(first.get("supplierIban").asText()).isEqualTo("FI2112345600000785");
        assertThat(first.get("paymentStatus").asText()).isEqualTo("OPEN");

        invoice.put("invoiceNumber", "T-101");
        invoice.remove("supplierIban");
        invoice.remove("paymentReference");
        JsonNode noAccount = json(call(HttpMethod.POST, "/api/v1/purchase-invoices", invoice, owner).andExpect(status().isCreated()));
        call(HttpMethod.POST, "/api/v1/purchase-invoices/" + noAccount.get("id").asLong() + "/approve", null, owner).andExpect(status().isBadRequest());

        long id = first.get("id").asLong();
        call(HttpMethod.POST, "/api/v1/purchase-invoices/payment-file", Map.of("invoiceIds", List.of(id)), owner).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/v1/purchase-invoices/" + id + "/approve", null, owner).andExpect(status().isNoContent());
        JsonNode approved = json(call(HttpMethod.GET, "/api/v1/purchase-invoices/" + id, null, owner));
        assertThat(approved.get("paymentStatus").asText()).isEqualTo("APPROVED");
        assertThat(approved.get("approvedByName").asText()).isEqualTo("Aa Bb");

        String date = LocalDate.now().plusDays(1).toString();
        String xml = call(HttpMethod.POST, "/api/v1/purchase-invoices/payment-file", Map.of("invoiceIds", List.of(id), "paymentDate", date), owner)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(xml).contains("urn:iso:std:iso:20022:tech:xsd:pain.001.001.03").contains("<CtrlSum>125.50</CtrlSum>")
            .contains("<IBAN>FI2112345600000785</IBAN>").contains("<Cd>SCOR</Cd>").contains("<Ref>1232</Ref>")
            .contains("<ReqdExctnDt>" + date + "</ReqdExctnDt>").contains("<Nm>Tukku &amp; Co</Nm>").contains("<BIC>NDEAFIHH</BIC>");
        JsonNode paid = json(call(HttpMethod.GET, "/api/v1/purchase-invoices/" + id, null, owner));
        assertThat(paid.get("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(paid.get("paidOn").asText()).isEqualTo(date);
        // Paid once only; a payment the bank did not make can be reopened.
        call(HttpMethod.POST, "/api/v1/purchase-invoices/payment-file", Map.of("invoiceIds", List.of(id)), owner).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/v1/purchase-invoices/" + id + "/reopen", null, owner).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/purchase-invoices/" + id, null, owner)).get("paymentStatus").asText()).isEqualTo("OPEN");

        // Another company cannot touch it.
        String other = signUp();
        call(HttpMethod.POST, "/api/v1/purchase-invoices/" + id + "/approve", null, other).andExpect(status().isNotFound());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Maksut " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "maksut-" + u + "@example.fi", "password", "salasana-123"))))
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
