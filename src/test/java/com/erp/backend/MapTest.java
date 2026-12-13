package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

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

import com.erp.backend.map.GeocodingJob;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/** The map: addresses looked up once, pins, manual fixes, a technician's route, nearest technicians, roles and the Pro plan. */
@SpringBootTest(properties = {"app.email.send-interval=PT1H", "app.map.geocoding-interval=PT10H"})
@AutoConfigureMockMvc
class MapTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> QUERIES = new CopyOnWriteArrayList<>();
    private static final Map<String, double[]> PLACES = Map.of(
        "Hämeenkatu 1, Tampere", new double[] {61.4981, 23.7600},
        "Itsenäisyydenkatu 2, Tampere", new double[] {61.4990, 23.7740},
        "Lempääläntie 10, Lempäälä", new double[] {61.3140, 23.7530},
        "Hervannan valtaväylä 5, Tampere", new double[] {61.4500, 23.8500});
    private static final String URL = start();

    @DynamicPropertySource
    static void geocoder(DynamicPropertyRegistry registry) {
        registry.add("app.map.geocoder.url", () -> URL);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private GeocodingJob geocoding;

    @Test
    void sitesAreLocatedRoutedAndMatchedToTechnicians() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long techId = json(call(HttpMethod.GET, "/api/v1/auth/me", null, technician)).get("userId").asLong();
        String u = UUID.randomUUID().toString().substring(0, 6);
        long a = job(owner, "Kartta A " + u, "Hämeenkatu 1, Tampere");
        long b = job(owner, "Kartta B " + u, "Lempääläntie 10, Lempäälä");
        long c = job(owner, "Kartta C " + u, "Itsenäisyydenkatu 2, Tampere");
        long lost = job(owner, "Kartta X " + u, "Olematon tie 99, Ei-missään");
        long fresh = job(owner, "Kartta uusi " + u, "Hervannan valtaväylä 5, Tampere");
        String day = "2027-01-12";
        schedule(owner, a, techId, day + "T08:00:00", day + "T09:00:00");
        schedule(owner, b, techId, day + "T10:00:00", day + "T11:00:00");
        schedule(owner, c, techId, day + "T13:00:00", day + "T15:00:00");

        // Newest first: this test's addresses are in the first run; a second run does not ask for them again.
        geocoding.runOnce(false);
        geocoding.runOnce(false);
        for (String address : List.of("Hämeenkatu 1, Tampere", "Lempääläntie 10, Lempäälä", "Itsenäisyydenkatu 2, Tampere", "Olematon tie 99, Ei-missään")) {
            assertThat(QUERIES.stream().filter(address::equals).count()).as(address).isEqualTo(1);
        }
        assertThat(QUERIES).noneMatch((q) -> q.contains("Kartta"));

        JsonNode pins = json(call(HttpMethod.GET, "/api/v1/map/pins?technicianId=" + techId + "&day=" + day, null, owner).andExpect(status().isOk()));
        assertThat(pins.get("pins")).hasSize(3);
        JsonNode all = json(call(HttpMethod.GET, "/api/v1/map/pins", null, owner));
        assertThat(all.get("missing").toString()).contains("Kartta X " + u, "Osoitetta ei löytynyt kartalta");

        // A to B to C goes to Lempäälä and back; A, C, B is shorter.
        JsonNode route = json(call(HttpMethod.GET, "/api/v1/map/route?technicianId=" + techId + "&day=" + day, null, owner).andExpect(status().isOk()));
        assertThat(route.get("stops")).hasSize(3);
        assertThat(route.get("stops").get(1).get("kmFromPrevious").asDouble()).isBetween(25.0, 30.0);
        assertThat(route.get("stops").get(1).get("minutesFromPrevious").asInt()).isBetween(30, 40);
        assertThat(route.get("suggestedOrder").toString()).isEqualTo("[" + a + "," + c + "," + b + "]");
        assertThat(route.get("suggestedKm").asDouble()).isLessThan(route.get("totalKm").asDouble());

        JsonNode nearest = json(call(HttpMethod.GET, "/api/v1/map/nearest?projectId=" + fresh + "&day=" + day, null, owner).andExpect(status().isOk()));
        assertThat(nearest.get(0).get("technicianId").asLong()).isEqualTo(techId);
        assertThat(nearest.get(0).get("visitsThatDay").asInt()).isEqualTo(3);
        assertThat(nearest.get(0).get("kmToNearestVisit").asDouble()).isLessThan(10);

        // A pin moved by hand stays even when lookups run again.
        call(HttpMethod.PUT, "/api/v1/map/job/" + lost + "/location", Map.of("latitude", 61.5, "longitude", 23.8), owner).andExpect(status().isNoContent());
        call(HttpMethod.PUT, "/api/v1/map/job/" + lost + "/location", Map.of("latitude", 40.0, "longitude", 23.8), owner).andExpect(status().isBadRequest());
        geocoding.runOnce(false);
        JsonNode moved = json(call(HttpMethod.GET, "/api/v1/map/pins", null, owner));
        boolean manual = false;
        for (JsonNode pin : moved.get("pins")) if (pin.get("id").asLong() == lost && pin.get("manual").asBoolean()) manual = true;
        assertThat(manual).isTrue();

        call(HttpMethod.GET, "/api/v1/map/pins", null, technician).andExpect(status().isForbidden());
    }

    @Test
    void theMapIsAProFeature() throws Exception {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String token = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kartta " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kartta-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
        call(HttpMethod.GET, "/api/v1/map/pins", null, token).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "PERUS"), token).andExpect(status().isOk());
        call(HttpMethod.GET, "/api/v1/map/pins", null, token).andExpect(status().isPaymentRequired());
        call(HttpMethod.GET, "/api/v1/map/config", null, token).andExpect(status().isOk());
    }

    // ---- helpers ----

    private long job(String token, String name, String address) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", "Asiakas Oy", "siteAddress", address), token)
            .andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private void schedule(String token, long job, long technician, String start, String end) throws Exception {
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/schedule", Map.of("technicianId", technician, "scheduledStart", start, "scheduledEnd", end,
            "visitStatus", "SCHEDULED"), token).andExpect(status().isOk());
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

    /** A stand-in for Nominatim: knows a few Tampere addresses. */
    private static String start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/search", (exchange) -> {
                String raw = exchange.getRequestURI().getRawQuery();
                String q = "";
                for (String part : raw.split("&")) if (part.startsWith("q=")) q = URLDecoder.decode(part.substring(2), StandardCharsets.UTF_8);
                QUERIES.add(q);
                double[] point = PLACES.get(q);
                byte[] out = (point == null ? "[]" : "[{\"lat\":\"" + point[0] + "\",\"lon\":\"" + point[1] + "\"}]").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, out.length);
                try (OutputStream stream = exchange.getResponseBody()) {
                    stream.write(out);
                }
            });
            server.start();
            return "http://localhost:" + server.getAddress().getPort();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
