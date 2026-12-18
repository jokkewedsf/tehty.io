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

/** The customer's billing profile (as in Jobi's customer form) and contact people, and what they change on invoices. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class CustomerProfileTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void billingProfileIsCheckedKeptAndUsedOnInvoices() throws Exception {
        String owner = signUp();
        call(HttpMethod.PUT, "/api/v1/admin/company", Map.of("name", "Profiili Oy", "businessId", "0112038-9", "iban", "FI2112345600000785",
            "paymentTermDays", 14), owner).andExpect(status().isOk());

        Map<String, Object> billing = new HashMap<>(Map.of("billingAttention", "c/o Isännöinti Oy", "billingAddress2", "PL 12",
            "invoiceEmail", "laskut@rakennus.example", "einvoiceOperatorName", "Maventa", "accountingId", "A-1001", "organisationId", "ORG-7",
            "vatMode", "REVERSE_CHARGE", "unitPricesWithVat", true, "priceAdjustment", "SURCHARGE", "marginMethod", "MARGIN"));
        billing.put("deliveryMethod", "Toimitus työmaalle");
        billing.put("deliveryTerms", "Vapaasti työmaalla");
        billing.put("deliveryCountry", "se");
        Map<String, Object> body = new HashMap<>(Map.of("name", "Rakennus Oy", "email", "info@rakennus.example", "billing", billing));
        JsonNode created = json(call(HttpMethod.POST, "/api/v1/customers", body, owner).andExpect(status().isOk()));
        long customer = created.get("id").asLong();
        JsonNode b = created.get("billing");
        assertThat(b.get("vatMode").asText()).isEqualTo("REVERSE_CHARGE");
        assertThat(b.get("deliveryCountry").asText()).isEqualTo("SE");
        assertThat(b.get("marginMethod").asText()).isEqualTo("MARGIN");
        assertThat(b.get("unitPricesWithVat").asBoolean()).isTrue();
        assertThat(b.get("billingAttention").asText()).isEqualTo("c/o Isännöinti Oy");

        // Wrong values are refused, and leaving the profile out of an update keeps it.
        for (Map.Entry<String, Object> wrong : Map.<String, Object>of("vatMode", "ZERO", "marginMethod", "BOTH", "invoiceEmail", "ei-osoite",
            "deliveryCountry", "Suomi", "priceAdjustment", "PLUS").entrySet()) {
            call(HttpMethod.PUT, "/api/v1/customers/" + customer, Map.of("name", "Rakennus Oy", "billing", Map.of(wrong.getKey(), wrong.getValue())), owner)
                .andExpect(status().isBadRequest());
        }
        JsonNode kept = json(call(HttpMethod.PUT, "/api/v1/customers/" + customer, Map.of("name", "Rakennus Oy", "email", "info@rakennus.example"), owner)
            .andExpect(status().isOk()));
        assertThat(kept.get("billing").get("accountingId").asText()).isEqualTo("A-1001");

        // A new invoice starts with the customer's reverse charge, e-mails go to the invoicing address, unit prices with VAT.
        long id = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner)).get("id").asLong();
        JsonNode draft = json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "LABOUR", "description", "Asennus", "quantity", 2, "unitPrice", 50), owner)
            .andExpect(status().isOk()));
        assertThat(draft.get("vatMode").asText()).isEqualTo("REVERSE_CHARGE");
        assertThat(draft.get("vat").decimalValue()).isEqualByComparingTo("0");
        assertThat(draft.get("total").decimalValue()).isEqualByComparingTo("100");
        assertThat(draft.get("customerEmail").asText()).isEqualTo("laskut@rakennus.example");
        assertThat(draft.get("unitPricesWithVat").asBoolean()).isTrue();

        // A customer without a profile still gets normal VAT.
        long plain = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Tavallinen Oy"), owner)).get("id").asLong();
        long other = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", plain), owner)).get("id").asLong();
        assertThat(json(call(HttpMethod.GET, "/api/v1/invoices/" + other, null, owner)).get("vatMode").asText()).isEqualTo("NORMAL");
    }

    @Test
    void contactPeopleAreAddedByAnyoneAndRemovedByTheOffice() throws Exception {
        String owner = signUp();
        String tech = invite(owner, "TECHNICIAN");
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Taloyhtiö"), owner)).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/contacts", Map.of("role", "Isännöitsijä"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/contacts", Map.of("name", "Ilona", "email", "ei sähköposti"), owner).andExpect(status().isBadRequest());
        JsonNode ilona = json(call(HttpMethod.POST, "/api/v1/customers/" + customer + "/contacts",
            Map.of("name", "Ilona Mäkelä", "role", "Isännöitsijä", "phone", "040 123 4567", "email", "ilona@isannointi.example"), owner).andExpect(status().isOk()));
        json(call(HttpMethod.POST, "/api/v1/customers/" + customer + "/contacts", Map.of("name", "Huoltomies Pekka", "phone", "050 765 4321"), tech).andExpect(status().isOk()));
        JsonNode list = json(call(HttpMethod.GET, "/api/v1/customers/" + customer + "/contacts", null, tech).andExpect(status().isOk()));
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.get(0).get("name").asText()).isEqualTo("Huoltomies Pekka");
        call(HttpMethod.DELETE, "/api/v1/customers/" + customer + "/contacts/" + ilona.get("id").asLong(), null, tech).andExpect(status().isForbidden());
        call(HttpMethod.DELETE, "/api/v1/customers/" + customer + "/contacts/" + ilona.get("id").asLong(), null, owner).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/customers/" + customer + "/contacts", null, owner)).size()).isEqualTo(1);

        // Another company sees neither the customer nor its contacts.
        String stranger = signUp();
        call(HttpMethod.GET, "/api/v1/customers/" + customer + "/contacts", null, stranger).andExpect(status().isNotFound());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Profiili " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "profiili-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private String invite(String owner, String role) throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode invite = json(call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "asentaja-" + u + "@example.fi",
            "firstName", "Asen", "lastName", "Taja", "role", role), owner).andExpect(status().isCreated()));
        String token = invite.get("link").asText().replaceAll(".*token=", "");
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/invites/accept").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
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
