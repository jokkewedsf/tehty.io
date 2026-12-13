package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/**
 * AI drafts against a stand-in for the Claude Messages API: what is sent (model, schema, fallback,
 * only the company's own data), roles, limits, logging and cost, refusals and broken drafts,
 * linking drafts to records, and the platform admin's settings.
 */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class AiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
    private static final FakeClaude CLAUDE = FakeClaude.start();

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry registry) {
        registry.add("app.ai.anthropic.api-key", () -> "test-key");
        registry.add("app.ai.anthropic.base-url", () -> CLAUDE.url);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        CLAUDE.replies.clear();
        CLAUDE.requests.clear();
    }

    @Test
    void jobReportIsADraftThatIsLoggedAndDecided() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = newJob(owner, "Lämmönjakohuoneen saneeraus " + unique());
        CLAUDE.reply(Map.of("workDone", "Vaihdettiin venttiilit.", "deviations", "", "weather", "", "workers", "Tero",
            "followUps", List.of("Tilaa DN20"), "customerSummary", "Venttiilit vaihdettu.", "missingInfo", List.of()), 1200, 300);

        JsonNode draft = json(ai("job-report", job, "vaihdettiin venttiilit tero oli mukana", null, technician,
            new MockMultipartFile("files", "kuva.jpg", "image/jpeg", JPEG)).andExpect(status().isOk()));
        assertThat(draft.get("draft").get("workDone").asText()).isEqualTo("Vaihdettiin venttiilit.");
        assertThat(draft.get("model").asText()).isEqualTo("claude-opus-5-5");
        // 1200 × $4 + 300 × $20 per million tokens = $0.0108 ≈ 0.0099 €.
        assertThat(draft.get("costEur").asDouble()).isBetween(0.0098, 0.0101);

        JsonNode sent = CLAUDE.requests.getLast();
        assertThat(sent.get("model").asText()).isEqualTo("claude-opus-5-5");
        assertThat(sent.get("fallbacks").asText()).isEqualTo("default");
        assertThat(CLAUDE.betas.getLast()).contains("server-side-fallback-2026-07-01");
        assertThat(sent.get("output_config").get("effort").asText()).isEqualTo("medium");
        assertThat(sent.get("output_config").get("format").get("schema").get("required").toString()).contains("workDone", "followUps");
        assertThat(sent.get("system").asText()).contains("Kirjoitat aina luonnoksen", "työmaan päiväkirjamerkintä");
        JsonNode content = sent.get("messages").get(0).get("content");
        assertThat(content.get(0).get("type").asText()).isEqualTo("image");
        assertThat(content.get(0).get("source").get("media_type").asText()).isEqualTo("image/jpeg");
        String text = content.get(1).get("text").asText();
        assertThat(text).contains("Lämmönjakohuoneen saneeraus", "vaihdettiin venttiilit tero oli mukana", "<data>");

        long run = draft.get("runId").asLong();
        Map<String, Object> logged = TenantScope.asSystem(() -> jdbc.queryForMap("select status, input_tokens, cost_micro_usd, output_json, user_name from ai_runs where id = ?", run));
        assertThat(logged.get("status")).isEqualTo("OK");
        assertThat(((Number) logged.get("cost_micro_usd")).longValue()).isEqualTo(10800);
        assertThat((String) logged.get("output_json")).contains("Vaihdettiin venttiilit.");

        call(HttpMethod.POST, "/api/v1/ai/runs/" + run + "/decision", Map.of("decision", "MAYBE"), technician).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/ai/runs/" + run + "/decision", Map.of("decision", "EDITED"), technician).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/ai/runs/" + run + "/decision", Map.of("decision", "ACCEPTED"), signUp()).andExpect(status().isNotFound());
        JsonNode log = json(call(HttpMethod.GET, "/api/v1/ai/runs", null, owner).andExpect(status().isOk()));
        assertThat(log.get(0).get("decision").asText()).isEqualTo("EDITED");
        assertThat(log.get(0).get("featureLabel").asText()).isEqualTo("Työraportti muistiinpanoista");
        call(HttpMethod.GET, "/api/v1/ai/runs", null, technician).andExpect(status().isForbidden());

        JsonNode statusView = json(call(HttpMethod.GET, "/api/v1/ai/status", null, technician));
        assertThat(statusView.get("available").asBoolean()).isTrue();
        assertThat(statusView.get("features").toString()).contains("JOB_REPORT").doesNotContain("INVOICE_CHECK");
    }

    @Test
    void rolesCompaniesAndFilesAreChecked() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = newJob(owner, "Rajat " + unique());
        ai("invoice-check", job, null, null, technician).andExpect(status().isForbidden());
        ai("demo-company", null, "x", null, owner).andExpect(status().isNotFound());
        ai("nonsense", job, null, null, owner).andExpect(status().isNotFound());
        ai("job-report", null, "x", null, owner).andExpect(status().isBadRequest());
        ai("job-report", job, "x", null, owner, new MockMultipartFile("files", "a.exe", "application/octet-stream", new byte[] {1, 2})).andExpect(status().isBadRequest());
        // Another company's job is not found, and nothing was sent.
        ai("job-report", job, "x", null, signUp()).andExpect(status().isNotFound());
        assertThat(CLAUDE.requests).isEmpty();
    }

    @Test
    void monthlyLimitStopsCalls() throws Exception {
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        Company company = signUpCompany();
        long job = newJob(company.token(), "Kiintiö");
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + company.tenantId() + "/ai-limit", Map.of("limitEur", 0), company.token()).andExpect(status().isForbidden());
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + company.tenantId() + "/ai-limit", Map.of("limitEur", 0), admin).andExpect(status().isOk());
        ai("job-report", job, "x", null, company.token()).andExpect(status().isTooManyRequests());
        assertThat(json(call(HttpMethod.GET, "/api/v1/ai/status", null, company.token())).get("reason").asText()).contains("kiintiö");

        Map<String, Object> clear = new HashMap<>();
        clear.put("limitEur", null);
        call(HttpMethod.PUT, "/api/v1/platform/tenants/" + company.tenantId() + "/ai-limit", clear, admin).andExpect(status().isOk());
        assertThat(json(call(HttpMethod.GET, "/api/v1/ai/status", null, company.token())).get("limitEur").asDouble()).isEqualTo(150.0);
    }

    @Test
    void refusalsAndBrokenDraftsAreNotShown() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = newJob(owner, "Virheet " + unique());
        CLAUDE.replies.add(FakeClaude.message("", "refusal", 100, 0));
        ai("checklist", job, null, null, owner).andExpect(status().isUnprocessableEntity());
        CLAUDE.reply(Map.of("tasks", List.of(Map.of("title", "Painekoe"))), 100, 20);
        ai("checklist", job, null, null, owner).andExpect(status().isBadGateway());
        CLAUDE.replies.add(FakeClaude.message("{\"tasks\": [", "max_tokens", 100, 16000));
        ai("checklist", job, null, null, owner).andExpect(status().isBadGateway());
        List<String> statuses = TenantScope.asSystem(() -> jdbc.queryForList(
            "select status from ai_runs where project_id = ? order by id", String.class, job));
        assertThat(statuses).containsExactly("REFUSED", "INVALID", "INVALID");
    }

    @Test
    void draftsAreLinkedToRecords() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = newJob(owner, "Linkitys " + unique());

        // Form fill: values are typed by field, unknown keys and photo fields dropped.
        long form = json(call(HttpMethod.POST, path(job, "forms"), Map.of("templateKey", "builtin:painekoe"), technician)).get("id").asLong();
        CLAUDE.reply(Map.of("values", List.of(
            Map.of("key", "testPressure", "value", "10.5", "confidence", "high", "note", "Kuva 1"),
            Map.of("key", "leaks", "value", "no", "confidence", "high", "note", ""),
            Map.of("key", "made_up", "value", "x", "confidence", "low", "note", "")), "warnings", List.of()), 500, 100);
        JsonNode filled = json(ai("form-fill", job, null, "{\"formId\": " + form + "}", technician).andExpect(status().isOk()));
        assertThat(filled.get("links").get("values").get("testPressure").asDouble()).isEqualTo(10.5);
        assertThat(filled.get("links").get("values").get("leaks").asBoolean()).isFalse();
        assertThat(filled.get("links").get("values").has("made_up")).isFalse();
        assertThat(CLAUDE.requests.getLast().toString()).contains("Koepaine").doesNotContain("\\\"signature\\\"");

        // Supplier invoice: the order number links the order and the job; differences are listed.
        Map<String, Object> order = Map.of("supplierName", "LVI-Tukku Oy", "supplierEmail", "tilaus-" + unique() + "@example.fi",
            "lines", List.of(Map.of("description", "Palloventtiili DN20", "quantity", 4, "unit", "kpl", "unitPrice", 20)));
        JsonNode created = json(call(HttpMethod.POST, path(job, "purchase-orders"), order, owner).andExpect(status().isCreated()));
        call(HttpMethod.POST, path(job, "purchase-orders/" + created.get("id").asLong() + "/send"), null, owner).andExpect(status().isOk());
        String number = created.get("number").asText();
        CLAUDE.reply(Map.ofEntries(Map.entry("supplierName", "LVI-Tukku Oy"), Map.entry("supplierBusinessId", "1234567-8"),
            Map.entry("invoiceNumber", "55123"), Map.entry("invoiceDate", "2026-12-01"), Map.entry("dueDate", "2026-12-15"),
            Map.entry("netAmount", 120), Map.entry("vatAmount", 30.6), Map.entry("reverseCharge", false),
            Map.entry("purchaseOrderNumber", number), Map.entry("projectCode", ""), Map.entry("warnings", List.of()),
            Map.entry("lines", List.of(Map.of("description", "Palloventtiili DN20", "quantity", 6, "unit", "kpl", "unitPrice", 20, "total", 120)))), 2000, 400);
        JsonNode read = json(ai("supplier-invoice", null, null, null, owner, new MockMultipartFile("files", "lasku.pdf", "application/pdf", "%PDF-1.4".getBytes()))
            .andExpect(status().isOk()));
        assertThat(read.get("links").get("purchaseOrderId").asLong()).isEqualTo(created.get("id").asLong());
        assertThat(read.get("links").get("projectId").asLong()).isEqualTo(job);
        assertThat(read.get("links").get("orderDifferences").toString()).contains("Määrä eroaa");
        assertThat(read.get("links").get("businessIdValid").asBoolean()).isFalse();
        assertThat(CLAUDE.requests.getLast().get("messages").get(0).get("content").get(0).get("type").asText()).isEqualTo("document");
        ai("supplier-invoice", null, null, null, technician).andExpect(status().isForbidden());
    }

    @Test
    void creditsRunOutThenPacksAndTopUpPayForDrafts() throws Exception {
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        Company company = signUpCompany();
        long job = newJob(company.token(), "Krediitit");
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PERUS"), company.token()).andExpect(status().isOk());
        // Perus has 50 credits a month; make the task list cost 30 so the second draft does not fit.
        call(HttpMethod.PUT, "/api/v1/platform/ai/features/checklist", Map.of("credits", 30), admin).andExpect(status().isOk());
        try {
            CLAUDE.reply(Map.of("tasks", List.of(Map.of("title", "Painekoe", "why", "Vaaditaan"))), 200, 50);
            assertThat(json(ai("checklist", job, null, null, company.token()).andExpect(status().isOk())).get("credits").asInt()).isEqualTo(30);
            ai("checklist", job, null, null, company.token()).andExpect(status().isPaymentRequired());
            assertThat(CLAUDE.requests).hasSize(1);

            call(HttpMethod.POST, "/api/v1/billing/ai-packs", null, company.token()).andExpect(status().isOk());
            CLAUDE.reply(Map.of("tasks", List.of()), 200, 50);
            ai("checklist", job, null, null, company.token()).andExpect(status().isOk());
            JsonNode afterPack = json(call(HttpMethod.GET, "/api/v1/billing", null, company.token())).get("ai");
            assertThat(afterPack.get("used").asInt()).isEqualTo(60);
            assertThat(afterPack.get("packBalance").asInt()).isEqualTo(490);

            // A failed call costs no credits.
            ai("checklist", job, null, null, company.token()).andExpect(status().isBadGateway());
            assertThat(json(call(HttpMethod.GET, "/api/v1/billing", null, company.token())).get("ai").get("packBalance").asInt()).isEqualTo(490);

            // Top-up: with 3.60 € ceiling and 0.12 € a credit, exactly one more 30-credit draft fits once the pack is gone.
            call(HttpMethod.PUT, "/api/v1/platform/ai/features/checklist", Map.of("credits", 49), admin).andExpect(status().isOk());
            for (int i = 0; i < 10; i++) {
                CLAUDE.reply(Map.of("tasks", List.of()), 10, 10);
                ai("checklist", job, null, null, company.token()).andExpect(status().isOk());
            }
            ai("checklist", job, null, null, company.token()).andExpect(status().isPaymentRequired());
            CLAUDE.replies.clear();
            call(HttpMethod.PUT, "/api/v1/billing/ai-topup", Map.of("enabled", true, "ceilingEur", 3.6), company.token()).andExpect(status().isOk());
            call(HttpMethod.PUT, "/api/v1/platform/ai/features/checklist", Map.of("credits", 30), admin).andExpect(status().isOk());
            CLAUDE.reply(Map.of("tasks", List.of()), 10, 10);
            ai("checklist", job, null, null, company.token()).andExpect(status().isOk());
            ai("checklist", job, null, null, company.token()).andExpect(status().isPaymentRequired());
            JsonNode billing = json(call(HttpMethod.GET, "/api/v1/billing", null, company.token()));
            assertThat(billing.get("ai").get("topupUsedEur").asDouble()).isEqualTo(3.6);
            assertThat(billing.get("nextInvoiceTotal").asDouble()).isEqualTo(59 + 49 + 3.6);
        } finally {
            CLAUDE.replies.clear();
            call(HttpMethod.PUT, "/api/v1/platform/ai/features/checklist", Map.of("credits", 1), admin).andExpect(status().isOk());
        }
    }

    @Test
    void importMappingSendsOnlyTheShapeOfValues() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        CLAUDE.reply(Map.of("mapping", List.of(Map.of("column", 0, "field", "name"), Map.of("column", 1, "field", "businessId"),
            Map.of("column", 1, "field", "notes"), Map.of("column", 7, "field", "email"), Map.of("column", 2, "field", "nonsense")), "notes", ""), 300, 60);
        String params = JSON.writeValueAsString(Map.of("kind", "CUSTOMERS", "headers", List.of("Firma", "Tunnus", "Muuta"),
            "sample", List.of(List.of("Salainen Asiakas Oy", "0112038-9", "040 123 4567"))));
        JsonNode draft = json(ai("import-mapping", null, null, params, owner).andExpect(status().isOk()));
        assertThat(draft.get("links").get("mapping").toString()).isEqualTo("{\"name\":0,\"businessId\":1}");
        String sent = CLAUDE.requests.getLast().toString();
        assertThat(sent).contains("Firma", "Saxxxxxx").doesNotContain("Salainen", "0112038", "123 4567");
        ai("import-mapping", null, null, params, TestAuth.login(mockMvc, "field@demo.local", "field123")).andExpect(status().isForbidden());
    }

    @Test
    void platformAdminSetsPromptModelAndEffort() throws Exception {
        String admin = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = newJob(admin, "Asetukset " + unique());
        call(HttpMethod.PUT, "/api/v1/platform/ai/features/work-description", Map.of("effort", "huge"), admin).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/platform/ai/features/work-description",
            Map.of("model", "claude-sonnet-5-5", "effort", "high", "prompt", "Kirjoita runomittaan."), admin).andExpect(status().isOk());
        try {
            CLAUDE.reply(Map.of("text", "Työ tehty."), 300, 50);
            JsonNode draft = json(ai("work-description", job, null, "{\"purpose\": \"INVOICE\"}", admin).andExpect(status().isOk()));
            assertThat(draft.get("model").asText()).isEqualTo("claude-sonnet-5-5");
            JsonNode sent = CLAUDE.requests.getLast();
            assertThat(sent.get("model").asText()).isEqualTo("claude-sonnet-5-5");
            assertThat(sent.get("output_config").get("effort").asText()).isEqualTo("high");
            assertThat(sent.get("system").asText()).contains("Kirjoita runomittaan.", "Kirjoitat aina luonnoksen");

            call(HttpMethod.PUT, "/api/v1/platform/ai/features/work-description", Map.of("enabled", false), admin).andExpect(status().isOk());
            ai("work-description", job, null, "{\"purpose\": \"INVOICE\"}", admin).andExpect(status().isServiceUnavailable());
            JsonNode view = json(call(HttpMethod.GET, "/api/v1/platform/ai", null, admin).andExpect(status().isOk()));
            assertThat(view.get("configured").asBoolean()).isTrue();
            assertThat(view.get("features").toString()).contains("\"customPrompt\":true");
        } finally {
            call(HttpMethod.PUT, "/api/v1/platform/ai/features/work-description", Map.of("enabled", true, "model", "", "effort", "", "prompt", ""), admin)
                .andExpect(status().isOk());
        }

        CLAUDE.reply(Map.of("industry", "SAHKO", "companyName", "Volttiveljet Oy", "businessId", "", "city", "Kuopio",
            "services", List.of("Sähköasennukset"), "sampleCustomers", List.of("As Oy Kallansilta"), "sampleCustomersInvented", true,
            "priceLevel", "NORMAL", "notes", ""), 400, 120);
        JsonNode demo = json(call(HttpMethod.POST, "/api/v1/platform/ai/demo-company", Map.of("text", "Volttiveljet tekee sähkötöitä Kuopiossa."), admin)
            .andExpect(status().isOk()));
        assertThat(demo.get("draft").get("industry").asText()).isEqualTo("SAHKO");
        Long tenant = TenantScope.asSystem(() -> jdbc.queryForObject("select tenant_id from ai_runs where id = ?", Long.class, demo.get("runId").asLong()));
        assertThat(tenant).isNull();
        call(HttpMethod.POST, "/api/v1/platform/ai/demo-company", Map.of("text", "x"), signUp()).andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private ResultActions ai(String feature, Long job, String notes, String params, String token, MockMultipartFile... files) throws Exception {
        var request = MockMvcRequestBuilders.multipart("/api/v1/ai/" + feature);
        for (MockMultipartFile file : files) request.file(file);
        if (job != null) request.param("projectId", String.valueOf(job));
        if (notes != null) request.param("notes", notes);
        if (params != null) request.param("params", params);
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private long newJob(String token, String name) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", "Asiakas Oy"), token)
            .andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private static String path(long job, String rest) {
        return "/api/v1/projects/" + job + "/" + rest;
    }

    private record Company(String token, long tenantId) {
    }

    private Company signUpCompany() throws Exception {
        String unique = unique();
        JsonNode session = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Äly " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "aly-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated()));
        String token = session.get("token").asText();
        long tenantId = json(call(HttpMethod.GET, "/api/v1/auth/me", null, token)).get("tenantId").asLong();
        return new Company(token, tenantId);
    }

    private String signUp() throws Exception {
        return signUpCompany().token();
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

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** Answers POST /v1/messages with queued replies and keeps what was sent. */
    static final class FakeClaude {
        final String url;
        final Deque<String> replies = new ArrayDeque<>();
        final Deque<JsonNode> requests = new ArrayDeque<>();
        final Deque<String> betas = new ArrayDeque<>();

        private FakeClaude(String url) {
            this.url = url;
        }

        static FakeClaude start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
                FakeClaude fake = new FakeClaude("http://localhost:" + server.getAddress().getPort());
                server.createContext("/v1/messages", (exchange) -> {
                    byte[] body = exchange.getRequestBody().readAllBytes();
                    synchronized (fake) {
                        fake.requests.add(JSON.readTree(body));
                        fake.betas.add(String.valueOf(exchange.getRequestHeaders().getFirst("anthropic-beta")));
                    }
                    String reply = fake.replies.poll();
                    if (reply != null) reply = reply.replace("__MODEL__", fake.requests.getLast().get("model").asText());
                    int code = reply == null ? 500 : 200;
                    byte[] out = (reply == null ? "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"no reply queued\"}}" : reply)
                        .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(code, out.length);
                    try (OutputStream stream = exchange.getResponseBody()) {
                        stream.write(out);
                    }
                });
                server.start();
                return fake;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        void reply(Object draft, long in, long out) {
            try {
                replies.add(message(JSON.writeValueAsString(draft), "end_turn", in, out));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        static String message(String text, String stopReason, long in, long out) {
            try {
                return JSON.writeValueAsString(Map.of("id", "msg_test", "type", "message", "role", "assistant", "model", "__MODEL__",
                    "content", text.isEmpty() ? List.of() : List.of(Map.of("type", "text", "text", text)), "stop_reason", stopReason,
                    "usage", Map.of("input_tokens", in, "output_tokens", out, "cache_read_input_tokens", 0, "cache_creation_input_tokens", 0)));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
