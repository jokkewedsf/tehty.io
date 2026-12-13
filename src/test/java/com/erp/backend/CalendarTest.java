package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.tenancy.TenantScope;

/**
 * Calendar sync against a stand-in for Google's OAuth and Calendar API: connect, push visits,
 * follow changes, busy times, token refresh and reconnect; and the personal feed link.
 */
@SpringBootTest(properties = {"app.email.send-interval=PT1H", "app.calendar.sync-initial-delay=PT1H"})
@AutoConfigureMockMvc
class CalendarTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final FakeGoogle GOOGLE = FakeGoogle.start();

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        registry.add("app.calendar.google.client-id", () -> "test-client");
        registry.add("app.calendar.google.client-secret", () -> "test-secret");
        registry.add("app.calendar.google.auth-url", () -> GOOGLE.url + "/auth");
        registry.add("app.calendar.google.token-url", () -> GOOGLE.url + "/token");
        registry.add("app.calendar.google.revoke-url", () -> GOOGLE.url + "/revoke");
        registry.add("app.calendar.google.api-url", () -> GOOGLE.url + "/calendar/v3");
    }

    @AfterAll
    static void stop() {
        GOOGLE.server.stop(0);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        GOOGLE.calls.clear();
        GOOGLE.events.clear();
        GOOGLE.accessToken = "acc-1";
        GOOGLE.refuseRefresh = false;
    }

    @Test
    void connectPushChangesAndBusyTimes() throws Exception {
        Company company = signUp();
        JsonNode overview = json(call(HttpMethod.GET, "/api/v1/calendar", null, company.token()).andExpect(status().isOk()));
        assertThat(overview.get("providers").get(0).get("configured").asBoolean()).isTrue();
        assertThat(overview.get("providers").get(1).get("configured").asBoolean()).isFalse(); // Microsoft not set up here
        call(HttpMethod.POST, "/api/v1/calendar/connections/microsoft/start", null, company.token()).andExpect(status().isServiceUnavailable());

        long project = scheduledJob(company, "Lämpöpumpun huolto", 2);
        String state = startAndGetState(company);
        String location = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/oauth/google/callback")
                .param("code", "good").param("state", state))
            .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).endsWith("/?kalenteri=ok");
        // The state is single use.
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/oauth/google/callback").param("code", "good").param("state", state))
            .andExpect(status().isBadRequest());

        assertThat(GOOGLE.calls).anyMatch((call) -> call.startsWith("POST /calendar/v3/calendars/primary/events") && call.contains("Lämpöpumpun huolto"));
        JsonNode status = json(call(HttpMethod.GET, "/api/v1/calendar", null, company.token())).get("providers").get(0);
        assertThat(status.get("connected").asBoolean()).isTrue();
        assertThat(status.get("accountEmail").asText()).isEqualTo("asentaja@example.fi");
        String stored = TenantScope.asSystem(() -> jdbc.queryForObject(
            "select access_token from calendar_connections where tenant_id = ?", String.class, company.id()));
        assertThat(stored).doesNotContain("acc-1"); // encrypted

        // Nothing changed: nothing sent. A new time: updated. Unscheduled: deleted.
        GOOGLE.calls.clear();
        JsonNode result = json(call(HttpMethod.POST, "/api/v1/calendar/connections/google/sync", null, company.token()).andExpect(status().isOk()));
        assertThat(result.get("created").asInt() + result.get("updated").asInt() + result.get("deleted").asInt()).isZero();
        schedule(company, project, company.userId(), LocalDateTime.now().plusDays(3).truncatedTo(ChronoUnit.HOURS));
        result = json(call(HttpMethod.POST, "/api/v1/calendar/connections/google/sync", null, company.token()));
        assertThat(result.get("updated").asInt()).isEqualTo(1);
        assertThat(GOOGLE.calls).anyMatch((call) -> call.startsWith("PATCH /calendar/v3/calendars/primary/events/evt-"));

        // Busy times: the other meeting counts, our own visit and free events do not; no titles are passed on.
        JsonNode busy = json(call(HttpMethod.GET, "/api/v1/calendar/busy?from=" + LocalDateTime.now().minusDays(1).toInstant(java.time.ZoneOffset.UTC)
            + "&to=" + LocalDateTime.now().plusDays(10).toInstant(java.time.ZoneOffset.UTC), null, company.token()).andExpect(status().isOk()));
        assertThat(busy).hasSize(1);
        assertThat(busy.get(0).get("userId").asLong()).isEqualTo(company.userId());
        assertThat(busy.toString()).doesNotContain("Hammaslääkäri");

        schedule(company, project, null, null);
        result = json(call(HttpMethod.POST, "/api/v1/calendar/connections/google/sync", null, company.token()));
        assertThat(result.get("deleted").asInt()).isEqualTo(1);
        assertThat(GOOGLE.calls).anyMatch((call) -> call.startsWith("DELETE /calendar/v3/calendars/primary/events/evt-"));

        call(HttpMethod.DELETE, "/api/v1/calendar/connections/google", null, company.token()).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/calendar", null, company.token())).get("providers").get(0).get("connected").asBoolean()).isFalse();
    }

    @Test
    void expiredTokenIsRefreshedAndARefusedRefreshAsksToReconnect() throws Exception {
        Company company = signUp();
        scheduledJob(company, "Ilmanvaihdon säätö", 1);
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/oauth/google/callback").param("code", "good").param("state", startAndGetState(company)))
            .andExpect(status().isFound());
        scheduledJob(company, "Toinen käynti", 4);

        GOOGLE.accessToken = "acc-2"; // acc-1 is now refused with 401
        call(HttpMethod.POST, "/api/v1/calendar/connections/google/sync", null, company.token()).andExpect(status().isOk());
        assertThat(GOOGLE.calls).anyMatch((call) -> call.startsWith("POST /token") && call.contains("grant_type=refresh_token"));

        GOOGLE.accessToken = "acc-3";
        GOOGLE.refuseRefresh = true;
        scheduledJob(company, "Kolmas käynti", 5);
        call(HttpMethod.POST, "/api/v1/calendar/connections/google/sync", null, company.token()).andExpect(status().isBadGateway());
        JsonNode provider = json(call(HttpMethod.GET, "/api/v1/calendar", null, company.token())).get("providers").get(0);
        assertThat(provider.get("status").asText()).isEqualTo("ERROR");
        assertThat(provider.get("lastError").asText()).contains("Yhdistä kalenteri uudelleen");
    }

    @Test
    void aTamperedOrForeignStateIsRefusedAndCancelGoesBack() throws Exception {
        Company company = signUp();
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/oauth/google/callback").param("code", "good").param("state", "made-up"))
            .andExpect(status().isBadRequest());
        String location = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/oauth/google/callback")
                .param("error", "access_denied").param("state", startAndGetState(company)))
            .andExpect(status().isFound()).andReturn().getResponse().getHeader("Location");
        assertThat(location).endsWith("/?kalenteri=peruttu");
    }

    @Test
    void feedLinkShowsOwnVisitsAndStopsWhenReplaced() throws Exception {
        Company company = signUp();
        scheduledJob(company, "Saunan kiukaan vaihto; uusi, iso", 1);
        JsonNode feed = json(call(HttpMethod.POST, "/api/v1/calendar/feed", Map.of("scope", "MINE"), company.token()).andExpect(status().isOk()));
        String url = feed.get("url").asText();
        assertThat(feed.get("googleUrl").asText()).startsWith("https://calendar.google.com/calendar/r?cid=webcal");
        String path = url.substring(url.indexOf("/api/"));
        var response = mockMvc.perform(MockMvcRequestBuilders.get(path)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("text/calendar");
        String ics = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(ics).startsWith("BEGIN:VCALENDAR\r\n").contains("SUMMARY:").contains("Saunan kiukaan vaihto\\; uusi\\, iso").endsWith("END:VCALENDAR\r\n");
        for (String line : ics.split("\r\n")) assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);

        Company other = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/calendar", null, other.token())).get("feed").isNull()).isTrue();

        call(HttpMethod.POST, "/api/v1/calendar/feed", Map.of("scope", "MINE"), company.token()).andExpect(status().isOk());
        mockMvc.perform(MockMvcRequestBuilders.get(path)).andExpect(status().isNotFound());
        call(HttpMethod.DELETE, "/api/v1/calendar/feed", null, company.token()).andExpect(status().isNoContent());
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/calendar/ics/nonsense.ics")).andExpect(status().isNotFound());

        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        call(HttpMethod.POST, "/api/v1/calendar/feed", Map.of("scope", "ALL"), technician).andExpect(status().isForbidden());
    }

    // --- helpers ---

    record Company(long id, long userId, String token) {
    }

    private String startAndGetState(Company company) throws Exception {
        String url = json(call(HttpMethod.POST, "/api/v1/calendar/connections/google/start", null, company.token()).andExpect(status().isOk()))
            .get("url").asText();
        assertThat(url).startsWith(GOOGLE.url + "/auth?client_id=test-client").contains("access_type=offline")
            .contains(URLDecoder.decode("redirect_uri=", StandardCharsets.UTF_8));
        String state = url.substring(url.indexOf("state=") + 6);
        return URLDecoder.decode(state, StandardCharsets.UTF_8);
    }

    private long scheduledJob(Company company, String name, int daysAhead) throws Exception {
        long project = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", "Asiakas Oy"), company.token())
            .andExpect(status().is2xxSuccessful())).get("id").asLong();
        schedule(company, project, company.userId(), LocalDateTime.now().plusDays(daysAhead).truncatedTo(ChronoUnit.HOURS).withHour(9));
        return project;
    }

    private void schedule(Company company, long project, Long userId, LocalDateTime start) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("technicianId", userId);
        body.put("scheduledStart", start == null ? null : start.toString());
        body.put("scheduledEnd", start == null ? null : start.plusHours(2).toString());
        call(HttpMethod.PUT, "/api/v1/projects/" + project + "/schedule", body, company.token()).andExpect(status().isOk());
    }

    private Company signUp() throws Exception {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        JsonNode session = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kalenteri " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kalenteri-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated()));
        return new Company(session.get("tenantId").asLong(), session.get("userId").asLong(), session.get("token").asText());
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

    /** Just enough of Google's token endpoint and Calendar API. */
    static final class FakeGoogle {
        final HttpServer server;
        final String url;
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicInteger ids = new AtomicInteger();
        final Map<String, String> events = new java.util.concurrent.ConcurrentHashMap<>();
        volatile String accessToken = "acc-1";
        volatile boolean refuseRefresh;

        private FakeGoogle(HttpServer server) {
            this.server = server;
            this.url = "http://localhost:" + server.getAddress().getPort();
        }

        static FakeGoogle start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
                FakeGoogle fake = new FakeGoogle(server);
                server.createContext("/", fake::handle);
                server.start();
                return fake;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private void handle(HttpExchange exchange) throws IOException {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            calls.add(method + " " + path + " " + body);
            if (path.equals("/token")) {
                if (body.contains("grant_type=authorization_code")) {
                    if (!body.contains("code=good")) { send(exchange, 400, "{\"error\":\"invalid_grant\"}"); return; }
                    String claims = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email\":\"asentaja@example.fi\"}".getBytes(StandardCharsets.UTF_8));
                    send(exchange, 200, "{\"access_token\":\"acc-1\",\"refresh_token\":\"ref-1\",\"expires_in\":3600,\"id_token\":\"x." + claims + ".y\"}");
                } else if (refuseRefresh) {
                    send(exchange, 400, "{\"error\":\"invalid_grant\"}");
                } else {
                    send(exchange, 200, "{\"access_token\":\"" + accessToken + "\",\"expires_in\":3600}");
                }
                return;
            }
            if (path.equals("/revoke")) { send(exchange, 200, "{}"); return; }
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (auth == null || !auth.equals("Bearer " + accessToken)) { send(exchange, 401, "{\"error\":\"unauthorized\"}"); return; }
            String base = "/calendar/v3/calendars/primary/events";
            if (path.equals(base) && method.equals("POST")) {
                String id = "evt-" + ids.incrementAndGet();
                events.put(id, body);
                send(exchange, 200, "{\"id\":\"" + id + "\"}");
            } else if (path.startsWith(base + "/") && method.equals("PATCH")) {
                String id = path.substring(base.length() + 1);
                if (!events.containsKey(id)) { send(exchange, 404, "{}"); return; }
                events.put(id, body);
                send(exchange, 200, "{\"id\":\"" + id + "\"}");
            } else if (path.startsWith(base + "/") && method.equals("DELETE")) {
                events.remove(path.substring(base.length() + 1));
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            } else if (path.equals(base) && method.equals("GET")) {
                String soon = LocalDateTime.now().plusDays(2).withHour(13).truncatedTo(ChronoUnit.HOURS).toInstant(java.time.ZoneOffset.UTC).toString();
                String later = LocalDateTime.now().plusDays(2).withHour(14).truncatedTo(ChronoUnit.HOURS).toInstant(java.time.ZoneOffset.UTC).toString();
                StringBuilder items = new StringBuilder("[{\"id\":\"other\",\"summary\":\"Hammaslääkäri\",\"start\":{\"dateTime\":\"" + soon
                    + "\"},\"end\":{\"dateTime\":\"" + later + "\"}},{\"id\":\"free\",\"transparency\":\"transparent\",\"start\":{\"dateTime\":\""
                    + soon + "\"},\"end\":{\"dateTime\":\"" + later + "\"}},{\"id\":\"allday\",\"start\":{\"date\":\"2030-01-01\"},\"end\":{\"date\":\"2030-01-02\"}}");
                for (String id : events.keySet()) {
                    items.append(",{\"id\":\"").append(id).append("\",\"start\":{\"dateTime\":\"").append(soon).append("\"},\"end\":{\"dateTime\":\"").append(later).append("\"}}");
                }
                send(exchange, 200, "{\"items\":" + items + "]}");
            } else {
                send(exchange, 404, "{}");
            }
        }

        private static void send(HttpExchange exchange, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }
    }
}
