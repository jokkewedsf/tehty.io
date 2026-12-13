package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** The job hub: contacts, sub-jobs, diary, sign-offs, complaints, costs, files, billing status and profitability. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class JobHubTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};
    private static final String SIGNATURE = "data:image/png;base64,iVBORw0KGgo=";

    @Autowired private MockMvc mockMvc;

    @Test
    void contactsSubJobsDiarySignoffsAndRoles() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = newJob(owner, "Keittiöremontti " + unique());

        JsonNode contact = json(call(HttpMethod.POST, path(job, "contacts"), Map.of("name", "Isännöitsijä Ilona", "role", "Isännöitsijä",
            "phone", "040 123 4567", "email", "ilona@isannointi.fi"), owner).andExpect(status().isCreated()));
        call(HttpMethod.POST, path(job, "contacts"), Map.of("name", "Väärä", "email", "ei-sahkoposti"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.DELETE, path(job, "contacts/" + contact.get("id").asLong()), null, technician).andExpect(status().isForbidden());

        JsonNode sub = json(call(HttpMethod.POST, path(job, "sub-jobs"), Map.of("name", "Asunto A 3"), owner).andExpect(status().isCreated()));
        call(HttpMethod.POST, path(sub.get("id").asLong(), "sub-jobs"), Map.of("name", "Liian syvä"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, path(job, "sub-jobs"), Map.of("name", "Asentajan alatyö"), technician).andExpect(status().isForbidden());
        JsonNode childSummary = json(call(HttpMethod.GET, "/api/v1/projects/" + sub.get("id").asLong(), null, owner));
        assertThat(childSummary.get("parentId").asLong()).isEqualTo(job);

        // The technician writes the day's diary; the same day again updates it.
        Map<String, Object> day = new HashMap<>(Map.of("date", LocalDate.now().toString(), "workDone", "Purettiin vanhat kaapistot", "weather", "Pilvistä, +2 °C"));
        call(HttpMethod.POST, path(job, "diary"), day, technician).andExpect(status().isOk());
        day.put("deviations", "Vesivahinko seinässä, kuvat otettu");
        call(HttpMethod.POST, path(job, "diary"), day, technician).andExpect(status().isOk());
        JsonNode diary = json(call(HttpMethod.GET, path(job, "diary"), null, owner));
        assertThat(diary).hasSize(1);
        assertThat(diary.get(0).get("deviations").asText()).contains("Vesivahinko");
        call(HttpMethod.POST, path(job, "diary"), Map.of("date", LocalDate.now().plusDays(5).toString(), "workDone", "Tulevaisuus"), technician)
            .andExpect(status().isBadRequest());

        call(HttpMethod.POST, path(job, "signoffs"), Map.of("kind", "HANDOVER", "signerName", "Asiakas Aino", "signatureData", SIGNATURE,
            "description", "Keittiö luovutettu"), technician).andExpect(status().isCreated());
        call(HttpMethod.POST, path(job, "signoffs"), Map.of("kind", "HANDOVER", "signerName", "Ilman allekirjoitusta"), technician)
            .andExpect(status().isBadRequest());

        call(HttpMethod.POST, path(job, "complaints"), Map.of("title", "Kaapin ovi ei mene kiinni"), technician).andExpect(status().isCreated());
        JsonNode summary = json(call(HttpMethod.GET, path(job, "hub"), null, owner).andExpect(status().isOk()));
        assertThat(summary.get("contacts").asInt()).isEqualTo(1);
        assertThat(summary.get("subJobs").asInt()).isEqualTo(1);
        assertThat(summary.get("diaryEntries").asInt()).isEqualTo(1);
        assertThat(summary.get("signoffs").asInt()).isEqualTo(1);
        assertThat(summary.get("complaintsOpen").asInt()).isEqualTo(1);
        // Money is not on a technician's tiles.
        assertThat(json(call(HttpMethod.GET, path(job, "hub"), null, technician)).get("unbilled").isNull()).isTrue();
        call(HttpMethod.GET, path(job, "economy"), null, technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, path(job, "costs"), Map.of("description", "Jäte", "amount", 50), technician).andExpect(status().isForbidden());

        // A complaint is closed only with a resolution.
        long complaint = json(call(HttpMethod.GET, path(job, "complaints"), null, owner)).get(0).get("id").asLong();
        call(HttpMethod.PUT, path(job, "complaints/" + complaint), Map.of("status", "RESOLVED"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, path(job, "complaints/" + complaint), Map.of("status", "RESOLVED", "resolution", "Sarana säädetty"), owner)
            .andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, path(job, "hub"), null, owner)).get("complaintsOpen").asInt()).isZero();
    }

    @Test
    void billingStatusMarkBilledAndProfitability() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = newJob(owner, "Laskutettava työ " + unique());
        JsonNode workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0);
        JsonNode material = json(call(HttpMethod.GET, "/api/v1/materials", null, owner)).get(0);
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("userId", 2, "projectId", job, "workTypeId", workType.get("id").asLong(),
            "workDate", LocalDate.now().toString(), "startTime", "08:00:00", "endTime", "12:00:00", "breakMinutes", 0, "description", "Asennus"), owner)
            .andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/materials", Map.of("materialId", material.get("id").asLong(), "quantity", 2), owner)
            .andExpect(status().is2xxSuccessful());

        JsonNode billing = json(call(HttpMethod.GET, path(job, "billing-status"), null, owner).andExpect(status().isOk()));
        assertThat(billing.get("state").asText()).isEqualTo("TO_BILL");
        double hourValue = 4 * workType.get("hourlyRate").asDouble();
        assertThat(billing.get("parts").get(0).get("total").asDouble()).isCloseTo(hourValue, within(0.01));
        assertThat(billing.get("percent").asInt()).isZero();

        call(HttpMethod.POST, path(job, "costs"), Map.of("costType", "OTHER", "description", "Jätelava", "amount", 120), owner).andExpect(status().isCreated());
        JsonNode economy = json(call(HttpMethod.GET, path(job, "economy"), null, owner).andExpect(status().isOk()));
        assertThat(economy.get("value").asDouble()).isCloseTo(billing.get("parts").get(0).get("total").asDouble() + billing.get("parts").get(1).get("total").asDouble(), within(0.01));
        assertThat(economy.get("parts").get(3).get("amount").asDouble()).isEqualTo(120.0);
        assertThat(economy.get("margin").asDouble()).isCloseTo(economy.get("value").asDouble() - economy.get("costs").asDouble(), within(0.01));
        // The manual cost also shows in the budget report.
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/cost-report", null, owner)).get("unbookedActual").asDouble())
            .isGreaterThanOrEqualTo(120.0);

        long sub = json(call(HttpMethod.POST, path(job, "sub-jobs"), Map.of("name", "Lisäosa"), owner)).get("id").asLong();
        call(HttpMethod.POST, path(sub, "costs"), Map.of("costType", "SUBCONTRACT", "description", "Aliurakka", "amount", 1000), owner).andExpect(status().isCreated());
        JsonNode withSub = json(call(HttpMethod.GET, path(job, "economy") + "?includeSubJobs=true", null, owner));
        assertThat(withSub.get("costs").asDouble()).isCloseTo(economy.get("costs").asDouble() + 1000, within(0.01));
        assertThat(withSub.get("subJobs").asInt()).isEqualTo(1);

        assertThat(json(call(HttpMethod.POST, path(job, "mark-billed"), null, owner)).get("marked").asInt()).isEqualTo(2);
        billing = json(call(HttpMethod.GET, path(job, "billing-status"), null, owner));
        assertThat(billing.get("state").asText()).isEqualTo("BILLED");
        assertThat(billing.get("percent").asInt()).isEqualTo(100);
        // Nothing is left to put on an invoice.
        JsonNode preview = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/billing", null, owner));
        assertThat(preview.toString()).doesNotContain("Asennus");
    }

    @Test
    void filesAreCheckedServedAndKeptPerCompany() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = newJob(owner, "Tiedostotyö " + unique());
        JsonNode file = json(upload(job, "Kuvat", new MockMultipartFile("file", "keittio ennen.png", "image/png", PNG), owner)
            .andExpect(status().isCreated()));
        assertThat(file.get("folder").asText()).isEqualTo("Kuvat");
        mockMvc.perform(MockMvcRequestBuilders.get(path(job, "files/" + file.get("id").asLong())).header("Authorization", "Bearer " + owner))
            .andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")));

        // A page renamed to .png, and a program, are refused.
        upload(job, null, new MockMultipartFile("file", "kuva.png", "image/png", "<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8)), owner)
            .andExpect(status().isBadRequest());
        upload(job, null, new MockMultipartFile("file", "asennus.exe", "application/octet-stream", new byte[] {'M', 'Z'}), owner)
            .andExpect(status().isBadRequest());

        String other = signUp();
        call(HttpMethod.GET, path(job, "files"), null, other).andExpect(status().isNotFound());
        mockMvc.perform(MockMvcRequestBuilders.get(path(job, "files/" + file.get("id").asLong())).header("Authorization", "Bearer " + other))
            .andExpect(status().isNotFound());
        assertThat(json(call(HttpMethod.GET, path(job, "files"), null, owner))).hasSize(1);
    }

    @Test
    void customerSendsAComplaintWithPhotosFromTheLink() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = newJob(owner, "Reklamaatiotyö " + unique());
        String url = json(call(HttpMethod.POST, path(job, "complaint-link"), null, owner).andExpect(status().isOk())).get("url").asText();
        assertThat(url).contains("/reklamaatio/?t=");
        String token = url.substring(url.indexOf("?t=") + 3);

        JsonNode page = json(mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/portal/complaints/" + token)).andExpect(status().isOk()));
        assertThat(page.get("jobName").asText()).startsWith("Reklamaatiotyö");
        mockMvc.perform(MockMvcRequestBuilders.multipart("/api/v1/portal/complaints/" + token)
                .file(new MockMultipartFile("photos", "vuoto.png", "image/png", PNG))
                .param("title", "Hana vuotaa").param("description", "Tippuu yöllä").param("name", "Asukas Aatu").param("contact", "040 555 1234"))
            .andExpect(status().isCreated());
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/portal/complaints/vaara-linkki")).andExpect(status().isNotFound());

        JsonNode complaints = json(call(HttpMethod.GET, path(job, "complaints"), null, owner));
        assertThat(complaints.get(0).get("source").asText()).isEqualTo("CUSTOMER");
        assertThat(complaints.get(0).get("files")).hasSize(1);
        assertThat(complaints.get(0).get("reporterContact").asText()).isEqualTo("040 555 1234");

        // A new link replaces the old one.
        call(HttpMethod.POST, path(job, "complaint-link"), null, owner).andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/portal/complaints/" + token)).andExpect(status().isNotFound());
    }

    // --- helpers ---

    private long newJob(String token, String name) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", "Asunto Oy Testi"), token)
            .andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private static String path(long job, String rest) {
        return "/api/v1/projects/" + job + "/" + rest;
    }

    private ResultActions upload(long job, String folder, MockMultipartFile file, String token) throws Exception {
        var request = MockMvcRequestBuilders.multipart(path(job, "files")).file(file).header("Authorization", "Bearer " + token);
        if (folder != null) request.param("folder", folder);
        return mockMvc.perform(request);
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Toinen " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "toinen-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
