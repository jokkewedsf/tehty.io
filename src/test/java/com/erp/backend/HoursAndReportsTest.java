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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A company with an admin and an invited field worker, each logging hours on one job. */
@SpringBootTest
@AutoConfigureMockMvc
class HoursAndReportsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    private String admin;
    private String worker;
    private long project;
    private long workType;

    @BeforeEach
    void setUp() throws Exception {
        admin = json(send(null, post("/api/auth/signup"), body("companyName", "Tunnit " + UUID.randomUUID(), "businessId", "0112038-9",
            "firstName", "Olli", "lastName", "Omistaja", "email", "o-" + UUID.randomUUID() + "@example.fi", "password", "salasana-123"))
            .andExpect(status().isCreated())).get("token").asText();
        String link = json(send(admin, post("/api/admin/invites"), body("email", "a-" + UUID.randomUUID() + "@example.fi",
            "firstName", "Aino", "lastName", "Asentaja"))).get("link").asText();
        worker = json(send(null, post("/api/auth/invites/accept"), body("token", link.replaceAll(".*token=", ""), "password", "asentaja-123"))
            .andExpect(status().isCreated())).get("token").asText();
        workType = json(send(admin, get("/api/worktypes"), null)).get(0).get("id").asLong(); // Asennustyö, cost 36 €/h
        project = json(send(admin, post("/api/projects"), body("name", "Keittiö", "clientName", "As Oy Koivu", "budget", 0))).get("id").asLong();
    }

    @Test
    void adminsSeeEveryonesHoursAndWorkersOnlyTheirOwn() throws Exception {
        hours(admin, "2026-12-07", "08:00", "12:00");
        hours(worker, "2026-12-08", "08:00", "14:00");
        hours(worker, "2026-12-20", "08:00", "10:00"); // outside the week

        send(admin, get("/api/timesheets?from=2026-12-07&to=2026-12-13"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].userName").value("Olli Omistaja"))
            .andExpect(jsonPath("$[1].userName").value("Aino Asentaja"))
            .andExpect(jsonPath("$[1].projectName").value("Keittiö"))
            .andExpect(jsonPath("$[1].totalHours").value(6.00));
        send(worker, get("/api/timesheets?from=2026-12-01&to=2026-12-31"), null)
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].userName").value("Aino Asentaja"));
        // A field worker cannot look at someone else's hours by asking for them.
        long adminId = json(send(admin, get("/api/auth/me"), null)).get("userId").asLong();
        send(worker, get("/api/timesheets?from=2026-12-01&to=2026-12-31&userId=" + adminId), null)
            .andExpect(jsonPath("$[0].userName").value("Aino Asentaja"));
    }

    @Test
    void adminsApproveHoursAndWorkersCannot() throws Exception {
        long id = hours(worker, "2026-12-08", "08:00", "12:00");
        send(worker, post("/api/timesheets/approve"), body("ids", List.of(id))).andExpect(status().isForbidden());
        send(admin, post("/api/timesheets/approve"), body("ids", List.of(id)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.approved").value(1));
        send(admin, get("/api/timesheets?from=2026-12-08&to=2026-12-08"), null)
            .andExpect(jsonPath("$[0].status").value("APPROVED"));
        // Approving again changes nothing.
        send(admin, post("/api/timesheets/approve"), body("ids", List.of(id))).andExpect(jsonPath("$.approved").value(0));
    }

    @Test
    void theRangeIsValidated() throws Exception {
        send(admin, get("/api/timesheets?from=2026-12-10&to=2026-12-01"), null).andExpect(status().isBadRequest());
        send(admin, get("/api/timesheets?from=2026-01-01&to=2026-12-31"), null).andExpect(status().isBadRequest());
    }

    @Test
    void jobReportShowsCostsInvoicingAndMargin() throws Exception {
        hours(worker, "2026-12-08", "08:00", "13:00"); // 5 h × 36 € = 180 € cost
        send(admin, get("/api/reports/jobs"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("Keittiö"))
            .andExpect(jsonPath("$[0].actualTotal").value(180.00))
            .andExpect(jsonPath("$[0].hours").value(5.00))
            .andExpect(jsonPath("$[0].invoicedNet").value(0.00));
        send(worker, get("/api/reports/jobs"), null).andExpect(status().isForbidden());
    }

    @Test
    void fieldWorkersCannotSeeSalesOrFinances() throws Exception {
        send(worker, get("/api/invoices"), null).andExpect(status().isForbidden());
        send(worker, get("/api/quotes"), null).andExpect(status().isForbidden());
        send(worker, post("/api/projects/" + project + "/invoices"), null).andExpect(status().isForbidden());
        send(worker, get("/api/projects/" + project + "/profitability"), null).andExpect(status().isForbidden());
        // Their work tools still work.
        send(worker, get("/api/projects/" + project), null).andExpect(status().isOk());
        send(worker, get("/api/customers"), null).andExpect(status().isOk());
        send(worker, get("/api/projects/" + project + "/budget-lines"), null).andExpect(status().isOk());
    }

    @Test
    void aJobCannotBillTheSameHoursTwice() throws Exception {
        send(admin, put("/api/admin/company"), body("name", "Laskutus " + UUID.randomUUID(), "businessId", "0112038-9",
            "iban", "FI2112345600000785", "paymentTermDays", 14)).andExpect(status().isOk());
        hours(worker, "2026-12-08", "08:00", "12:00"); // 4 h × 58.50 € = 234 € net

        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(234.00));
        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Työllä ei ole laskuttamattomia tunteja tai materiaaleja"));

        // New hours after the first invoice go on the next one, alone.
        hours(worker, "2026-12-09", "08:00", "10:00");
        send(admin, post("/api/projects/" + project + "/invoices"), null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.subtotal").value(117.00));
        send(admin, get("/api/dashboard"), null).andExpect(jsonPath("$.unbilledHours").value(0));
    }

    private long hours(String token, String date, String start, String end) throws Exception {
        return json(send(token, post("/api/timesheets"), body("projectId", project, "workTypeId", workType, "workDate", date,
            "startTime", start, "endTime", end, "breakMinutes", 0)).andExpect(status().isOk())).get("id").asLong();
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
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
