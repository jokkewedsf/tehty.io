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

/** A new company with a field worker; one job per test. */
@SpringBootTest
@AutoConfigureMockMvc
class ContractBillingTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    private String admin;
    private String worker;
    private long project;
    private long workType;
    private long material;

    @BeforeEach
    void setUp() throws Exception {
        admin = json(send(null, post("/api/auth/signup"), body("companyName", "Urakka " + UUID.randomUUID(), "businessId", "0112038-9",
            "firstName", "Olli", "lastName", "Omistaja", "email", "o-" + UUID.randomUUID() + "@example.fi", "password", "salasana-123"))
            .andExpect(status().isCreated())).get("token").asText();
        send(admin, put("/api/admin/company"), body("name", "Urakka Oy " + UUID.randomUUID(), "businessId", "0112038-9",
            "iban", "FI2112345600000785", "paymentTermDays", 14)).andExpect(status().isOk());
        String link = json(send(admin, post("/api/admin/invites"), body("email", "a-" + UUID.randomUUID() + "@example.fi",
            "firstName", "Aino", "lastName", "Asentaja"))).get("link").asText();
        worker = json(send(null, post("/api/auth/invites/accept"), body("token", link.replaceAll(".*token=", ""), "password", "asentaja-123"))
            .andExpect(status().isCreated())).get("token").asText();
        workType = json(send(admin, get("/api/worktypes"), null)).get(0).get("id").asLong(); // Asennustyö 58.50 €/h
        material = id(send(admin, post("/api/materials"), body("name", "Kaapeli", "sku", "K-1", "category", "Sähkö",
            "purchasePrice", 20, "salesPrice", 35, "vat", 25.5, "stockQuantity", 50, "reorderPoint", 1)));
        project = id(send(admin, post("/api/projects"), body("name", "Saneeraus", "clientName", "As Oy Koivu", "budget", 0)));
    }

    @Test
    void timeAndMaterialInvoiceHasLinesForHoursMaterialsExtraWorkAndRebilledPurchases() throws Exception {
        send(worker, post("/api/timesheets"), body("projectId", project, "workTypeId", workType, "workDate", "2026-12-08",
            "startTime", "08:00", "endTime", "12:00", "breakMinutes", 0)).andExpect(status().isOk());
        send(admin, post("/api/projects/" + project + "/materials"), body("materialId", material, "quantity", 2)).andExpect(status().isOk());
        long extra = id(send(admin, post("/api/projects/" + project + "/extra-works"), body("title", "Lisäpistorasia", "amount", 300, "workSharePercent", 70)));
        send(admin, post("/api/projects/" + project + "/extra-works/" + extra + "/decision"), body("decision", "APPROVED", "name", "Mikko Mäkinen"))
            .andExpect(jsonPath("$.status").value("APPROVED"));
        long purchase = id(send(admin, post("/api/purchase-invoices"), body("supplierName", "Tukku Oy", "invoiceNumber", "T-1",
            "invoiceDate", "2026-12-01", "netAmount", 100, "vatAmount", 25.5, "reverseCharge", false)));
        send(admin, post("/api/purchase-invoices/" + purchase + "/allocations"), body("projectId", project, "amount", 100,
            "billable", true, "markupPercent", 10)).andExpect(jsonPath("$.allocations[0].billable").value(true));

        send(admin, get("/api/projects/" + project + "/billing"), null)
            .andExpect(jsonPath("$.nextInvoice.length()").value(4))
            .andExpect(jsonPath("$.nextInvoiceNet").value(714.00));

        // 4 h × 58.50 + 2 × 35 + 300 + 100 × 1.10 = 234 + 70 + 300 + 110 = 714 €; work = 234 + 210 = 444 €.
        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines.length()").value(4))
            .andExpect(jsonPath("$.lines[0].description").value("Työ: Asennustyö"))
            .andExpect(jsonPath("$.lines[0].quantity").value(4.00))
            .andExpect(jsonPath("$.lines[1].description").value("Kaapeli (K-1)"))
            .andExpect(jsonPath("$.lines[2].kind").value("PURCHASE"))
            .andExpect(jsonPath("$.lines[2].amount").value(110.00))
            .andExpect(jsonPath("$.lines[3].description").value("Lisätyö: Lisäpistorasia"))
            .andExpect(jsonPath("$.subtotal").value(714.00))
            .andExpect(jsonPath("$.labourNet").value(444.00));

        // Everything is now billed; the re-billed purchase row is locked.
        send(admin, post("/api/projects/" + project + "/invoices"), null).andExpect(status().isConflict());
        long allocation = json(send(admin, get("/api/purchase-invoices/" + purchase), null)).get("allocations").get(0).get("id").asLong();
        send(admin, patch("/api/purchase-invoices/" + purchase + "/allocations/" + allocation), body("billable", false))
            .andExpect(status().isConflict());
        send(admin, delete("/api/purchase-invoices/" + purchase + "/allocations/" + allocation), null).andExpect(status().isConflict());
    }

    @Test
    void fixedPriceJobsAreBilledByPaymentSchedule() throws Exception {
        send(admin, post("/api/projects/" + project + "/instalments"), body("name", "Aloitus", "amount", 1000))
            .andExpect(status().isConflict()); // the job is still time-and-material
        send(admin, put("/api/projects/" + project + "/billing"), body("mode", "FIXED_PRICE", "workSharePercent", 60)).andExpect(status().isOk());
        long first = id(send(admin, post("/api/projects/" + project + "/instalments"), body("name", "Purkutyöt valmiit", "amount", 3000)));
        id(send(admin, post("/api/projects/" + project + "/instalments"), body("name", "Luovutus", "amount", 2000)));
        // Hours on a fixed-price job are a cost, not billed.
        send(worker, post("/api/timesheets"), body("projectId", project, "workTypeId", workType, "workDate", "2026-12-08",
            "startTime", "08:00", "endTime", "12:00", "breakMinutes", 0)).andExpect(status().isOk());

        send(admin, get("/api/projects/" + project + "/billing"), null)
            .andExpect(jsonPath("$.mode").value("FIXED_PRICE"))
            .andExpect(jsonPath("$.contractTotal").value(5000.00))
            .andExpect(jsonPath("$.nextInvoice.length()").value(0));
        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Urakalla ei ole laskutettavia lisätöitä tai ostoja. Laskuta urakka maksuerinä."));

        send(admin, post("/api/projects/" + project + "/instalments/" + first + "/invoice"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].description").value("Maksuerä 1/2: Purkutyöt valmiit"))
            .andExpect(jsonPath("$.subtotal").value(3000.00))
            .andExpect(jsonPath("$.labourNet").value(1800.00));
        send(admin, post("/api/projects/" + project + "/instalments/" + first + "/invoice"), null).andExpect(status().isConflict());
        send(admin, delete("/api/projects/" + project + "/instalments/" + first), null).andExpect(status().isConflict());
        send(admin, put("/api/projects/" + project + "/billing"), body("mode", "TIME_AND_MATERIAL")).andExpect(status().isConflict());
        send(admin, get("/api/projects/" + project + "/billing"), null).andExpect(jsonPath("$.instalmentsInvoiced").value(3000.00));
    }

    @Test
    void theCustomerApprovesExtraWorkThroughALink() throws Exception {
        // A field worker records it on site, without a price.
        long work = id(send(worker, post("/api/projects/" + project + "/extra-works"), body("title", "Lattiakaivon vaihto",
            "description", "Vanha kaivo haljennut")));
        send(worker, put("/api/projects/" + project + "/extra-works/" + work), body("title", "X", "amount", 1)).andExpect(status().isForbidden());
        send(worker, get("/api/projects/" + project + "/billing"), null).andExpect(status().isForbidden());
        send(admin, post("/api/projects/" + project + "/extra-works/" + work + "/share"), null)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Hinnoittele lisätyö ennen kuin asiakas hyväksyy sen"));

        send(admin, put("/api/projects/" + project + "/extra-works/" + work), body("title", "Lattiakaivon vaihto",
            "description", "Vanha kaivo haljennut", "amount", 400)).andExpect(status().isOk());
        String link = json(send(admin, post("/api/projects/" + project + "/extra-works/" + work + "/share"), null)).get("link").asText();
        String token = link.replaceAll(".*\\?t=", "");

        send(null, get("/api/portal/extra-work/" + token), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Lattiakaivon vaihto"))
            .andExpect(jsonPath("$.total").value(502.00))
            .andExpect(jsonPath("$.projectName").value("Saneeraus"));
        send(null, post("/api/portal/extra-work/" + token + "/respond"), body("decision", "ACCEPTED", "name", " "))
            .andExpect(status().isBadRequest());
        send(null, post("/api/portal/extra-work/" + token + "/respond"), body("decision", "ACCEPTED", "name", "Mikko Mäkinen"))
            .andExpect(jsonPath("$.status").value("APPROVED"));
        send(null, post("/api/portal/extra-work/" + token + "/respond"), body("decision", "REJECTED", "name", "Mikko"))
            .andExpect(status().isConflict());
        send(admin, put("/api/projects/" + project + "/extra-works/" + work), body("title", "Muutettu", "amount", 1))
            .andExpect(status().isConflict());

        send(worker, get("/api/projects/" + project + "/extra-works"), null)
            .andExpect(jsonPath("$[0].status").value("APPROVED"))
            .andExpect(jsonPath("$[0].decisionName").value("Mikko Mäkinen"))
            .andExpect(jsonPath("$[0].createdBy").value("Aino Asentaja"));
        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(jsonPath("$.lines[0].description").value("Lisätyö: Lattiakaivon vaihto"))
            .andExpect(jsonPath("$.lines[0].amount").value(400.00));
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder request, Object body) throws Exception {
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
