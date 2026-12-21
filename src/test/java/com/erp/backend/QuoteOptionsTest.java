package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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

import com.erp.backend.quotes.QuoteFollowUps;
import com.erp.backend.repositories.OutboxEmailRepository;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Lisävalinnat on quotes and automatic quote follow-ups. */
@SpringBootTest(properties = {"app.email.send-interval=PT1H", "app.quotes.follow-up-cron=-"})
@AutoConfigureMockMvc
class QuoteOptionsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private QuoteFollowUps followUps;
    @Autowired private OutboxEmailRepository emails;

    @Test
    void customerTicksOptionsAndTheJobBudgetFollows() throws Exception {
        String owner = signUp();
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Maija", "email", "maija-" + UUID.randomUUID() + "@example.fi"), owner)).get("id").asLong();
        JsonNode quote = json(call(HttpMethod.POST, "/api/v1/quotes/calculate", Map.of("customerId", customer, "title", "Ilmalämpöpumppu", "laborHours", 10), owner)
            .andExpect(status().isOk()));
        long id = quote.get("id").asLong();
        call(HttpMethod.POST, "/api/v1/quotes/" + id + "/options", Map.of("title", "", "amount", 100), owner).andExpect(status().isBadRequest());
        long wall = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/options", Map.of("title", "Seinäteline", "description", "Ulkoyksikön teline", "amount", 200), owner)
            .andExpect(status().isOk())).get("id").asLong();
        long pipe = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/options", Map.of("title", "Lisäputkitus 5 m", "amount", 300), owner)).get("id").asLong();
        assertThat(json(call(HttpMethod.GET, "/api/v1/quotes/" + id + "/options", null, owner)).get(0).get("amountWithVat").decimalValue()).isEqualByComparingTo("251");

        String token = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/share", null, owner)).get("shareToken").asText();
        JsonNode page = json(publicCall(HttpMethod.GET, "/api/v1/portal/" + token, null).andExpect(status().isOk()));
        assertThat(page.get("options").size()).isEqualTo(2);
        JsonNode accepted = json(publicCall(HttpMethod.POST, "/api/v1/portal/" + token + "/respond",
            Map.of("decision", "ACCEPTED", "name", "Maija", "options", List.of(wall, 999999))).andExpect(status().isOk()));
        assertThat(accepted.get("options").get(0).get("selected").asBoolean()).isTrue();
        assertThat(accepted.get("options").get(1).get("selected").asBoolean()).isFalse();
        // After the answer the options are fixed.
        call(HttpMethod.POST, "/api/v1/quotes/" + id + "/options", Map.of("title", "Myöhäinen", "amount", 1), owner).andExpect(status().isConflict());
        call(HttpMethod.DELETE, "/api/v1/quotes/" + id + "/options/" + pipe, null, owner).andExpect(status().isConflict());

        {
            JsonNode job = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/convert-to-project", Map.of(), owner).andExpect(status().isOk()));
            assertThat(job.get("budget").decimalValue()).isEqualByComparingTo(quote.get("totalAmount").decimalValue().add(new java.math.BigDecimal("251")));
        }
    }

    @Test
    void followUpsGoOutOnTheCompanysDaysAndByHand() throws Exception {
        String owner = signUp();
        String email = "tarjous-" + UUID.randomUUID().toString().substring(0, 6) + "@example.fi";
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Pekka", "email", email), owner)).get("id").asLong();
        long id = json(call(HttpMethod.POST, "/api/v1/quotes/calculate", Map.of("customerId", customer, "title", "Katto", "laborHours", 8), owner)).get("id").asLong();
        // Not sent yet: no follow-up by hand.
        call(HttpMethod.POST, "/api/v1/quotes/" + id + "/follow-up", null, owner).andExpect(status().isConflict());
        JsonNode shared = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/share", null, owner));
        assertThat(shared.get("sentAt").isNull()).isFalse();

        ObjectNode settings = (ObjectNode) json(call(HttpMethod.GET, "/api/v1/company/settings", null, owner));
        settings.set("quoteFollowUp", JSON.valueToTree(Map.of("enabled", true, "firstDays", 3, "secondDays", 2, "text", "Muistutus")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isBadRequest());
        settings.set("quoteFollowUp", JSON.valueToTree(Map.of("enabled", true, "firstDays", 3, "secondDays", 7, "text", "Ehditkö katsoa tarjouksen?")));
        call(HttpMethod.PUT, "/api/v1/admin/company/settings", settings, owner).andExpect(status().isOk());

        LocalDateTime sent = LocalDateTime.parse(shared.get("sentAt").asText());
        TenantScope.asSystem(() -> followUps.run(sent.plusDays(2)));
        assertThat(count(email)).isZero();
        TenantScope.asSystem(() -> followUps.run(sent.plusDays(3)));
        assertThat(count(email)).isEqualTo(1);
        TenantScope.asSystem(() -> followUps.run(sent.plusDays(4)));
        assertThat(count(email)).isEqualTo(1);
        TenantScope.asSystem(() -> followUps.run(sent.plusDays(7)));
        assertThat(count(email)).isEqualTo(2);
        TenantScope.asSystem(() -> followUps.run(sent.plusDays(20)));
        assertThat(count(email)).isEqualTo(2);
        String body = TenantScope.asSystem(() -> emails.findAll().stream().filter((m) -> email.equals(m.getRecipient())).findFirst().orElseThrow().getBody());
        assertThat(body).contains("Ehditkö katsoa tarjouksen?", "/portaali/?t=" + shared.get("shareToken").asText());

        // By hand, and the count shows on the quote.
        JsonNode after = json(call(HttpMethod.POST, "/api/v1/quotes/" + id + "/follow-up", null, owner).andExpect(status().isOk()));
        assertThat(after.get("followUpsSent").asInt()).isEqualTo(3);
        // An answered quote gets no more.
        publicCall(HttpMethod.POST, "/api/v1/portal/" + shared.get("shareToken").asText() + "/respond", Map.of("decision", "REJECTED", "name", "Pekka")).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/quotes/" + id + "/follow-up", null, owner).andExpect(status().isConflict());
    }

    private long count(String email) {
        return TenantScope.asSystem(() -> emails.findAll().stream().filter((m) -> email.equals(m.getRecipient()) && m.getSubject().startsWith("Muistutus")).count());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        String token = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Tarjous " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "tarjous-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
        return token;
    }

    private ResultActions publicCall(HttpMethod method, String path, Object body) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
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
