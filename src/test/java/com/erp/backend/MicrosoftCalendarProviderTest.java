package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import com.erp.backend.calendar.CalendarEvent;
import com.erp.backend.calendar.CalendarProvider;
import com.erp.backend.calendar.MicrosoftCalendarProvider;

/** The Microsoft Graph adapter against a stand-in server: token exchange, event body, busy times. */
class MicrosoftCalendarProviderTest {

    @Test
    void talksToGraphAsDocumented() throws Exception {
        List<String> calls = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", (exchange) -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String path = exchange.getRequestURI().getPath();
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body
                + " prefer=" + exchange.getRequestHeaders().getFirst("Prefer"));
            if (path.equals("/token")) {
                String claims = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"preferred_username\":\"toimisto@yritys.fi\"}".getBytes(StandardCharsets.UTF_8));
                send(exchange, "{\"access_token\":\"ms-acc\",\"refresh_token\":\"ms-ref\",\"expires_in\":3600,\"id_token\":\"a." + claims + ".b\"}");
            } else if (path.equals("/v1.0/me/events")) {
                send(exchange, "{\"id\":\"AAMk-1\"}");
            } else if (path.equals("/v1.0/me/calendarView")) {
                send(exchange, "{\"value\":["
                    + "{\"id\":\"meeting\",\"showAs\":\"busy\",\"start\":{\"dateTime\":\"2027-03-01T08:00:00.0000000\"},\"end\":{\"dateTime\":\"2027-03-01T09:30:00.0000000\"}},"
                    + "{\"id\":\"lunch\",\"showAs\":\"free\",\"start\":{\"dateTime\":\"2027-03-01T10:00:00.0000000\"},\"end\":{\"dateTime\":\"2027-03-01T11:00:00.0000000\"}},"
                    + "{\"id\":\"AAMk-1\",\"showAs\":\"busy\",\"start\":{\"dateTime\":\"2027-03-01T12:00:00.0000000\"},\"end\":{\"dateTime\":\"2027-03-01T13:00:00.0000000\"}},"
                    + "{\"id\":\"holiday\",\"isAllDay\":true,\"showAs\":\"busy\",\"start\":{\"dateTime\":\"2027-03-01T00:00:00.0000000\"},\"end\":{\"dateTime\":\"2027-03-02T00:00:00.0000000\"}}]}");
            } else {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            }
        });
        server.start();
        try {
            String base = "http://localhost:" + server.getAddress().getPort();
            MicrosoftCalendarProvider provider = new MicrosoftCalendarProvider("id", "secret", base + "/authorize", base + "/token", base + "/v1.0");
            assertThat(provider.authorizationUrl("st", "https://tehty.io/cb")).contains("offline_access").contains("Calendars.ReadWrite").contains("state=st");

            CalendarProvider.Tokens tokens = provider.exchange("code", "https://tehty.io/cb");
            assertThat(tokens.email()).isEqualTo("toimisto@yritys.fi");
            assertThat(tokens.refreshToken()).isEqualTo("ms-ref");

            String id = provider.upsert("ms-acc", null, new CalendarEvent("visit-1@tehty.io", 1L, "TY-1 Huolto", "Asiakas: A", "Katu 1",
                Instant.parse("2027-03-01T07:00:00Z"), Instant.parse("2027-03-01T09:00:00Z"), null));
            assertThat(id).isEqualTo("AAMk-1");
            assertThat(calls).anyMatch((call) -> call.startsWith("POST /v1.0/me/events")
                && call.contains("\"dateTime\":\"2027-03-01T07:00:00\"") && call.contains("\"timeZone\":\"UTC\"") && call.contains("\"subject\":\"TY-1 Huolto\""));

            List<CalendarProvider.Busy> busy = provider.busy("ms-acc", Instant.parse("2027-03-01T00:00:00Z"), Instant.parse("2027-03-02T00:00:00Z"), Set.of("AAMk-1"));
            assertThat(busy).containsExactly(new CalendarProvider.Busy(Instant.parse("2027-03-01T08:00:00Z"), Instant.parse("2027-03-01T09:30:00Z")));
            assertThat(calls).anyMatch((call) -> call.contains("calendarView") && call.contains("prefer=outlook.timezone=\"UTC\""));
        } finally {
            server.stop(0);
        }
    }

    private static void send(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
