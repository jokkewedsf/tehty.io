package com.erp.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each test signs up its own company, so the demo data stays untouched. */
@SpringBootTest
@AutoConfigureMockMvc
class PurchaseInvoiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    private String token;
    private long kitchen;
    private long sauna;
    private long kitchenSubcontract;
    private long saunaMaterials;

    @BeforeEach
    void setUpCompany() throws Exception {
        token = signUp();
        kitchen = id(send(post("/api/projects"), body("name", "Keittiö", "clientName", "As Oy A", "budget", 0)));
        sauna = id(send(post("/api/projects"), body("name", "Sauna", "clientName", "As Oy B", "budget", 0)));
        kitchenSubcontract = id(send(post("/api/projects/" + kitchen + "/budget-lines"),
            body("code", "1650", "name", "Laatoitus, aliurakka", "costType", "SUBCONTRACT", "budgetAmount", 1000)));
        saunaMaterials = id(send(post("/api/projects/" + sauna + "/budget-lines"),
            body("code", "1620", "name", "Materiaalit", "costType", "MATERIAL", "budgetAmount", 500)));
    }

    @Test
    void invoiceSplitOverTwoJobsCountsAsTheirCosts() throws Exception {
        long invoice = id(send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-1001", 1000, 255, false)));

        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", kitchen, "budgetLineId", kitchenSubcontract, "amount", 700))
            .andExpect(jsonPath("$.status").value("PARTIAL"))
            .andExpect(jsonPath("$.unallocatedAmount").value(300.00));
        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", sauna, "budgetLineId", saunaMaterials, "amount", 300, "description", "Kiukaan kivet"))
            .andExpect(jsonPath("$.status").value("ALLOCATED"))
            .andExpect(jsonPath("$.allocations[1].projectName").value("Sauna"))
            .andExpect(jsonPath("$.allocations[1].budgetLineCode").value("1620"));

        send(get("/api/projects/" + kitchen + "/cost-report"), null)
            .andExpect(jsonPath("$.lines[0].actual").value(700.00))
            .andExpect(jsonPath("$.lines[0].usedPercent").value(70));
        send(get("/api/projects/" + sauna + "/cost-report"), null)
            .andExpect(jsonPath("$.lines[0].actual").value(300.00));
        send(get("/api/projects/" + sauna + "/purchases"), null)
            .andExpect(jsonPath("$[0].supplierName").value("Laatta Oy"))
            .andExpect(jsonPath("$[0].invoiceNumber").value("L-1001"))
            .andExpect(jsonPath("$[0].amount").value(300.00));

        // VAT is not a project cost; a purchase without a line shows up as unbooked.
        long loose = id(send(post("/api/purchase-invoices"), invoice("Kuljetus Oy", "K-5", 80, 20.40, false)));
        send(post("/api/purchase-invoices/" + loose + "/allocations"), body("projectId", kitchen, "amount", 80)).andExpect(status().isOk());
        send(get("/api/projects/" + kitchen + "/cost-report"), null)
            .andExpect(jsonPath("$.unbookedActual").value(80.00))
            .andExpect(jsonPath("$.actualTotal").value(780.00));
    }

    @Test
    void allocationsCannotExceedTheInvoiceOrCrossProjects() throws Exception {
        long invoice = id(send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-2002", 500, 127.50, false)));
        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", kitchen, "amount", 400)).andExpect(status().isOk());
        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", kitchen, "amount", 150))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Kohdistus ylittää laskun summan. Kohdistamatta on 100,00 €."));
        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", kitchen, "budgetLineId", saunaMaterials, "amount", 50))
            .andExpect(status().isBadRequest());
        // The net amount cannot drop below what is already allocated.
        send(put("/api/purchase-invoices/" + invoice), invoice("Laatta Oy", "L-2002", 300, 76.50, false))
            .andExpect(status().isBadRequest());
    }

    @Test
    void theSameSupplierInvoiceCannotBeEnteredTwice() throws Exception {
        send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-3003", 100, 25.50, false)).andExpect(status().isCreated());
        send(post("/api/purchase-invoices"), invoice(" laatta oy ", "L-3003", 100, 25.50, false))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Toimittajan lasku L-3003 on jo kirjattu"));
        // Another supplier may use the same number.
        send(post("/api/purchase-invoices"), invoice("Putki Oy", "L-3003", 100, 25.50, false)).andExpect(status().isCreated());
        // With a business ID, the name may be written differently and it is still the same supplier.
        Map<String, Object> first = invoice("Sähkö Oy", "S-1", 100, 25.50, false);
        first.put("supplierBusinessId", "0112038-9");
        send(post("/api/purchase-invoices"), first).andExpect(status().isCreated());
        Map<String, Object> again = invoice("Sähkö Oy Ab", "S-1", 100, 25.50, false);
        again.put("supplierBusinessId", "0112038-9");
        send(post("/api/purchase-invoices"), again).andExpect(status().isConflict());
    }

    @Test
    void invoiceDetailsAreValidated() throws Exception {
        send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-4", 100, 25.50, true))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Käännetyn verovelvollisuuden laskulla ei ole arvonlisäveroa"));
        send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-4", 100, 0, true)).andExpect(status().isCreated());

        Map<String, Object> late = invoice("Laatta Oy", "L-5", 100, 25.50, false);
        late.put("dueDate", "2026-11-01");
        send(post("/api/purchase-invoices"), late)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Eräpäivä ei voi olla ennen laskun päivää"));
        send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-6", 0, 0, false)).andExpect(status().isBadRequest());
        Map<String, Object> badId = invoice("Laatta Oy", "L-7", 100, 25.50, false);
        badId.put("supplierBusinessId", "0112038-8");
        send(post("/api/purchase-invoices"), badId).andExpect(status().isBadRequest());
    }

    @Test
    void removingAnAllocationOrTheInvoiceTakesTheCostBackOff() throws Exception {
        long invoice = id(send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-8", 600, 153, false)));
        JsonNode allocated = json(send(post("/api/purchase-invoices/" + invoice + "/allocations"),
            body("projectId", kitchen, "budgetLineId", kitchenSubcontract, "amount", 600)));
        long allocation = allocated.get("allocations").get(0).get("id").asLong();

        // A budget line with a purchase on it cannot be deleted.
        send(delete("/api/projects/" + kitchen + "/budget-lines/" + kitchenSubcontract), null).andExpect(status().isConflict());

        send(delete("/api/purchase-invoices/" + invoice + "/allocations/" + allocation), null)
            .andExpect(jsonPath("$.status").value("OPEN"));
        send(get("/api/projects/" + kitchen + "/cost-report"), null).andExpect(jsonPath("$.lines[0].actual").value(0.00));

        send(post("/api/purchase-invoices/" + invoice + "/allocations"), body("projectId", kitchen, "amount", 600)).andExpect(status().isOk());
        send(delete("/api/purchase-invoices/" + invoice), null).andExpect(status().isNoContent());
        send(get("/api/projects/" + kitchen + "/cost-report"), null).andExpect(jsonPath("$.actualTotal").value(0.00));
    }

    @Test
    void onlyTheCompanysAdminsSeeItsPurchaseInvoices() throws Exception {
        long invoice = id(send(post("/api/purchase-invoices"), invoice("Laatta Oy", "L-9", 100, 25.50, false)));

        String worker = TestAuth.login(mockMvc, "field@demo.local", "field123");
        mockMvc.perform(get("/api/purchase-invoices").header("Authorization", "Bearer " + worker))
            .andExpect(status().isForbidden());

        String otherCompany = signUp();
        mockMvc.perform(get("/api/purchase-invoices/" + invoice).header("Authorization", "Bearer " + otherCompany))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/purchase-invoices").header("Authorization", "Bearer " + otherCompany))
            .andExpect(jsonPath("$.length()").value(0));
    }

    private Map<String, Object> invoice(String supplier, String number, double net, double vat, boolean reverseCharge) {
        return body("supplierName", supplier, "invoiceNumber", number, "invoiceDate", "2026-12-01", "dueDate", "2026-12-15",
            "netAmount", net, "vatAmount", vat, "reverseCharge", reverseCharge);
    }

    private String signUp() throws Exception {
        String saved = token;
        token = null;
        String result = json(send(post("/api/auth/signup"), body(
            "companyName", "Ostot " + UUID.randomUUID(), "businessId", "0112038-9",
            "firstName", "Olli", "lastName", "Omistaja",
            "email", "olli-" + UUID.randomUUID() + "@example.fi", "password", "salasana-123"))
            .andExpect(status().isCreated())).get("token").asText();
        token = saved;
        return result;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private long id(ResultActions result) throws Exception {
        return json(result.andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private static Map<String, Object> body(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
