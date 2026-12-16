package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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

import com.erp.backend.entities.OutboxEmail;
import com.erp.backend.repositories.OutboxEmailRepository;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Laskun kieli and lähetystapa: the email in the customer's language with the virtual barcode, and marking an invoice sent. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class InvoiceSendingTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private OutboxEmailRepository emails;

    @Test
    void invoiceGoesOutInTheCustomersLanguage() throws Exception {
        String owner = signUp();
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Lahetys Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "paymentTermDays", 14), owner).andExpect(status().isOk());
        String address = "kund-" + UUID.randomUUID().toString().substring(0, 6) + "@example.se";
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Kund Ab", "email", address, "invoiceLanguage", "sv"), owner)
            .andExpect(status().isOk())).get("id").asLong();
        long id = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "LABOUR", "description", "Arbete", "quantity", 1, "unitPrice", 100), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/send-email", Map.of(), owner).andExpect(status().isConflict());
        JsonNode done = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/finish", null, owner).andExpect(status().isOk()));
        assertThat(done.get("language").asText()).isEqualTo("sv");
        assertThat(done.get("delivery").asText()).isEqualTo("EMAIL");
        assertThat(done.get("sentVia").isNull()).isTrue();

        JsonNode sent = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/send-email", Map.of(), owner).andExpect(status().isOk()));
        assertThat(sent.get("sentVia").asText()).isEqualTo("EMAIL");
        OutboxEmail mail = TenantScope.asSystem(() -> emails.findAll().stream().filter((e) -> address.equals(e.getRecipient())).findFirst().orElseThrow());
        assertThat(mail.getSubject()).isEqualTo("Faktura " + done.get("number").asText());
        assertThat(mail.getBody()).contains("Förfallodag").contains("125,50 €").contains("FI21 1234 5600 0007 85").contains("Med vänliga hälsningar");
        String code = mail.getBody().replaceAll("(?s).*Virtuell streckkod: (\\d+).*", "$1");
        assertThat(code).hasSize(54).startsWith("42112345600000785000125500");

        JsonNode paper = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/mark-sent", Map.of("via", "PAPER"), owner).andExpect(status().isOk()));
        assertThat(paper.get("sentVia").asText()).isEqualTo("PAPER");
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/mark-sent", Map.of("via", "PIGEON"), owner).andExpect(status().isBadRequest());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Lahetys " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "lahetys-" + u + "@example.fi", "password", "salasana-123"))))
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
