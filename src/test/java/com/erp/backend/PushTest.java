package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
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
import org.springframework.jdbc.core.JdbcTemplate;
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

/** Push to the native apps: device registration, FCM (Android) and APNs (iPhone) through stubs, dead tokens removed, app origins allowed. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class PushTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String[]> CALLS = new CopyOnWriteArrayList<>();
    private static final KeyPair RSA = keys("RSA");
    private static final KeyPair EC = keys("EC");
    private static final HttpServer SERVER = start();

    private static KeyPair keys(String algorithm) {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance(algorithm);
            if (algorithm.equals("EC")) g.initialize(new ECGenParameterSpec("secp256r1"));
            else g.initialize(2048);
            return g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String pem(KeyPair pair) {
        return "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----";
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", (exchange) -> {
                String path = exchange.getRequestURI().getPath();
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                CALLS.add(new String[] {path, auth == null ? "" : auth, body});
                int code = 200;
                String reply = "{}";
                if (path.equals("/token")) reply = "{\"access_token\":\"ya29.test\",\"expires_in\":3600}";
                else if (path.startsWith("/3/device/gone")) { code = 410; reply = "{\"reason\":\"Unregistered\"}"; }
                byte[] out = reply.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(code, out.length);
                exchange.getResponseBody().write(out);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void push(DynamicPropertyRegistry registry) throws Exception {
        String base = "http://127.0.0.1:" + SERVER.getAddress().getPort();
        registry.add("app.push.fcm.project-id", () -> "kentta-test");
        registry.add("app.push.fcm.url", () -> base);
        registry.add("app.push.fcm.service-account", () -> {
            try {
                return JSON.writeValueAsString(Map.of("client_email", "push@kentta-test.iam.gserviceaccount.com", "private_key", pem(RSA), "token_uri", base + "/token"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        registry.add("app.push.apns.key-id", () -> "KEY123");
        registry.add("app.push.apns.team-id", () -> "TEAM456");
        registry.add("app.push.apns.private-key", () -> pem(EC));
        registry.add("app.push.apns.topic", () -> "io.tehty.kentta");
        registry.add("app.push.apns.url", () -> base);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void scheduledVisitReachesBothPhonesAndDeadTokensGo() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode signup = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("companyName", "Push " + u + " Oy", "businessId", "0112038-9", "firstName", "Pekka", "lastName", "Push",
                "email", "push-" + u + "@example.fi", "password", "salasana-123")))).andExpect(status().isCreated()));
        String token = signup.get("token").asText();
        long me = signup.get("userId").asLong();
        call(HttpMethod.POST, "/api/v1/me/devices", Map.of("platform", "windows", "token", "x"), token).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/me/devices", Map.of("platform", "android", "token", "fcm-" + u), token).andExpect(status().isNoContent());
        call(HttpMethod.POST, "/api/v1/me/devices", Map.of("platform", "ios", "token", "apns" + u), token).andExpect(status().isNoContent());
        call(HttpMethod.POST, "/api/v1/me/devices", Map.of("platform", "ios", "token", "gone" + u), token).andExpect(status().isNoContent());

        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Patterihuolto", "clientName", "Asiakas", "siteAddress", "Katu 3"), token)).get("id").asLong();
        CALLS.clear();
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/schedule", Map.of("technicianId", me, "scheduledStart", "2028-04-11T08:30:00"), token).andExpect(status().isOk());
        for (int i = 0; i < 50 && CALLS.stream().filter((c) -> !c[0].equals("/token")).count() < 3; i++) Thread.sleep(100);

        String[] fcm = CALLS.stream().filter((c) -> c[0].equals("/v1/projects/kentta-test/messages:send")).findFirst().orElseThrow();
        assertThat(fcm[1]).isEqualTo("Bearer ya29.test");
        JsonNode message = JSON.readTree(fcm[2]).get("message");
        assertThat(message.get("token").asText()).isEqualTo("fcm-" + u);
        assertThat(message.get("notification").get("title").asText()).isEqualTo("Uusi käynti");
        assertThat(message.get("notification").get("body").asText()).isEqualTo("Patterihuolto, 11.4. klo 8.30, Katu 3");
        assertThat(message.get("data").get("jobId").asText()).isEqualTo(String.valueOf(job));
        String assertion = CALLS.stream().filter((c) -> c[0].equals("/token")).findFirst().orElseThrow()[2];
        assertThat(assertion).contains("grant_type=").contains("assertion=");

        String[] apns = CALLS.stream().filter((c) -> c[0].equals("/3/device/apns" + u)).findFirst().orElseThrow();
        JsonNode aps = JSON.readTree(apns[2]).get("aps");
        assertThat(aps.get("alert").get("title").asText()).isEqualTo("Uusi käynti");
        assertThat(verifiesEs256(apns[1].substring("bearer ".length()))).isTrue();

        // Apple said the "gone" phone is no longer there: its token is removed.
        for (int i = 0; i < 50 && count("gone" + u) > 0; i++) Thread.sleep(100);
        assertThat(count("gone" + u)).isZero();
        assertThat(count("fcm-" + u)).isEqualTo(1);

        // The same visit again is not news; logging out removes the phone.
        CALLS.clear();
        call(HttpMethod.PUT, "/api/v1/projects/" + job + "/schedule", Map.of("technicianId", me, "scheduledStart", "2028-04-11T08:30:00"), token).andExpect(status().isOk());
        Thread.sleep(400);
        assertThat(CALLS).isEmpty();
        call(HttpMethod.DELETE, "/api/v1/me/devices?token=fcm-" + u, null, token).andExpect(status().isNoContent());
        assertThat(count("fcm-" + u)).isZero();
    }

    @Test
    void theAppsMayCallTheApiAndAppLinkFilesWaitForSettings() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.options("/api/v1/auth/login").header("Origin", "capacitor://localhost")
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "content-type"))
            .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "capacitor://localhost"));
        mockMvc.perform(MockMvcRequestBuilders.options("/api/v1/auth/login").header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
        mockMvc.perform(MockMvcRequestBuilders.get("/.well-known/assetlinks.json")).andExpect(status().isNotFound());
    }

    private int count(String token) {
        Integer n = TenantScope.asSystem(() -> jdbc.queryForObject("select count(*) from device_tokens where token = ?", Integer.class, token));
        return n == null ? 0 : n;
    }

    /** Checks the APNs provider token with the public key: header ES256, R‖S signature. */
    private static boolean verifiesEs256(String jwt) throws Exception {
        String[] parts = jwt.split("\\.");
        JsonNode head = JSON.readTree(Base64.getUrlDecoder().decode(parts[0]));
        if (!"ES256".equals(head.get("alg").asText()) || !"KEY123".equals(head.get("kid").asText())) return false;
        byte[] raw = Base64.getUrlDecoder().decode(parts[2]);
        byte[] der = toDer(Arrays.copyOfRange(raw, 0, 32), Arrays.copyOfRange(raw, 32, 64));
        Signature v = Signature.getInstance("SHA256withECDSA");
        v.initVerify(EC.getPublic());
        v.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        return v.verify(der);
    }

    private static byte[] toDer(byte[] r, byte[] s) {
        byte[] rb = new BigInteger(1, r).toByteArray();
        byte[] sb = new BigInteger(1, s).toByteArray();
        byte[] out = new byte[6 + rb.length + sb.length];
        out[0] = 0x30;
        out[1] = (byte) (4 + rb.length + sb.length);
        out[2] = 0x02;
        out[3] = (byte) rb.length;
        System.arraycopy(rb, 0, out, 4, rb.length);
        out[4 + rb.length] = 0x02;
        out[5 + rb.length] = (byte) sb.length;
        System.arraycopy(sb, 0, out, 6 + rb.length, sb.length);
        return out;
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
