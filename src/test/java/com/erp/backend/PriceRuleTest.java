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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Hinnoittelusäännöt: the most specific rule wins and the price goes onto the customer's job. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PriceRuleTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void customerPricesFollowTheMostSpecificRule() throws Exception {
        String owner = signUp();
        String tech = invite(owner, "TECHNICIAN");
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Isännöinti Oy"), owner)).get("id").asLong();
        long pipe = material(owner, "Putki", "LVI", 100);
        long valve = material(owner, "Venttiili", "LVI", 40);
        long cable = material(owner, "Kaapeli", "Sähkö", 50);

        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("discountPercent", 5), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("category", "LVI", "discountPercent", 10), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("materialId", valve, "fixedPrice", 30), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("category", "LVI", "fixedPrice", 1), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("discountPercent", 120), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("discountPercent", 5), tech).andExpect(status().isForbidden());
        // A new rule for the same target replaces the old one.
        call(HttpMethod.POST, "/api/v1/customers/" + customer + "/price-rules", Map.of("category", "LVI", "discountPercent", 12), owner).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/customers/" + customer + "/price-rules", null, owner)).size()).isEqualTo(3);

        Map<Long, String> prices = new java.util.HashMap<>();
        json(call(HttpMethod.GET, "/api/v1/customers/" + customer + "/prices", null, tech).andExpect(status().isOk()))
            .forEach((p) -> prices.put(p.get("materialId").asLong(), p.get("price").decimalValue().stripTrailingZeros().toPlainString() + " " + p.get("rule").asText()));
        assertThat(prices.get(pipe)).isEqualTo("88 -12 % (LVI)");
        assertThat(prices.get(valve)).isEqualTo("30 Sovittu hinta");
        assertThat(prices.get(cable)).isEqualTo("47.5 -5 % (kaikki)");

        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Putkiremontti", "clientName", "Isännöinti Oy", "customerId", customer), owner)).get("id").asLong();
        JsonNode line = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/materials", Map.of("materialId", pipe, "quantity", 2), tech).andExpect(status().isOk()));
        assertThat(line.get("unitPrice").decimalValue()).isEqualByComparingTo("88");
        long other = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Muu", "clientName", "Joku"), owner)).get("id").asLong();
        assertThat(json(call(HttpMethod.POST, "/api/v1/projects/" + other + "/materials", Map.of("materialId", pipe, "quantity", 1), tech)).get("unitPrice").decimalValue())
            .isEqualByComparingTo("100");
    }

    private long material(String token, String name, String category, int price) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/materials", Map.of("name", name, "sku", name.toUpperCase(), "category", category, "purchasePrice", price / 2,
            "salesPrice", price, "vat", 25.5, "stockQuantity", 10), token).andExpect(status().isOk())).get("id").asLong();
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Hinta " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "hinta-" + u + "@example.fi", "password", "salasana-123"))))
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
