package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/** The customer card: Trade Register lookup by Y-tunnus, delivery address and invoicing defaults. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class CustomerCardTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpServer REGISTER = start();

    @Autowired private MockMvc mockMvc;

    /** A stand-in for the PRH open data API with one company in its v3 answer format. */
    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v3/companies", (exchange) -> {
                String query = exchange.getRequestURI().getQuery();
                String body = query != null && query.contains("0112038-9") ? """
                    {"totalResults":1,"companies":[{"businessId":{"value":"0112038-9"},
                     "names":[{"name":"Vanha Nimi Oy","type":"1","endDate":"2019-01-01"},{"name":"LVI-Tukku Oy","type":"1","endDate":null},{"name":"Tukku","type":"3"}],
                     "website":{"url":"www.lvi-tukku.fi"},
                     "addresses":[{"type":1,"street":"Teollisuuskatu","buildingNumber":"5","postCode":"33100","postOffices":[{"city":"TAMPERE","languageCode":"1"}]},
                                  {"type":2,"street":"","postOfficeBox":"12","postCode":"33101","postOffices":[{"city":"TAMMERFORS","languageCode":"2"},{"city":"TAMPERE","languageCode":"1"}]}]}]}
                    """ : "{\"totalResults\":0,\"companies\":[]}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void register(DynamicPropertyRegistry registry) {
        registry.add("app.company-lookup.url", () -> "http://127.0.0.1:" + REGISTER.getAddress().getPort() + "/v3");
    }

    @AfterAll
    static void stop() {
        REGISTER.stop(0);
    }

    @Test
    void lookupFillsCompanyDetailsFromTheRegister() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        JsonNode found = json(call(HttpMethod.GET, "/api/v1/customers/lookup?businessId=0112038-9", null, owner).andExpect(status().isOk()));
        assertThat(found.get("name").asText()).isEqualTo("LVI-Tukku Oy");
        assertThat(found.get("address").asText()).isEqualTo("PL 12");
        assertThat(found.get("postalCode").asText()).isEqualTo("33101");
        assertThat(found.get("city").asText()).isEqualTo("Tampere");
        call(HttpMethod.GET, "/api/v1/customers/lookup?businessId=1234567-8", null, owner).andExpect(status().isBadRequest());
        call(HttpMethod.GET, "/api/v1/customers/lookup?businessId=1234567-1", null, owner).andExpect(status().isNotFound());
    }

    @Test
    void customerCardKeepsAddressesAndInvoicingDefaults() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        Map<String, Object> card = new HashMap<>(Map.of("name", "Kortti " + UUID.randomUUID().toString().substring(0, 6) + " Oy", "address", "Laskukatu 1",
            "postalCode", "00100", "city", "Helsinki", "deliveryAddress", "Työmaantie 9", "deliveryPostalCode", "02100", "deliveryCity", "Espoo"));
        card.putAll(Map.of("invoiceDelivery", "EINVOICE", "paymentTermDays", 21, "invoiceLanguage", "sv", "purchaseMarginPercent", 12.5, "notes", "Avain huoltomiehellä"));
        JsonNode saved = json(call(HttpMethod.POST, "/api/v1/customers", card, owner).andExpect(status().isOk()));
        long id = saved.get("id").asLong();
        assertThat(saved.get("deliveryCity").asText()).isEqualTo("Espoo");
        assertThat(saved.get("paymentTermDays").asInt()).isEqualTo(21);
        assertThat(saved.get("invoiceLanguage").asText()).isEqualTo("sv");
        assertThat(saved.get("purchaseMarginPercent").decimalValue()).isEqualByComparingTo("12.5");

        call(HttpMethod.PUT, "/api/v1/customers/" + id, Map.of("name", saved.get("name").asText(), "invoiceDelivery", "FAX"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/customers/" + id, Map.of("name", saved.get("name").asText(), "paymentTermDays", 400), owner).andExpect(status().isBadRequest());
        // A negative term clears the customer's own term, so the company default applies again.
        JsonNode cleared = json(call(HttpMethod.PUT, "/api/v1/customers/" + id, Map.of("name", saved.get("name").asText(), "paymentTermDays", -1,
            "deliveryAddress", ""), owner).andExpect(status().isOk()));
        assertThat(cleared.get("paymentTermDays").isNull()).isTrue();
        assertThat(cleared.get("deliveryAddress").isNull()).isTrue();
        assertThat(cleared.get("invoiceLanguage").asText()).isEqualTo("sv");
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
