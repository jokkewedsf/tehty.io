package com.erp.backend;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "salasana-123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void loginReturnsATokenThatAuthenticatesRequests() throws Exception {
        String email = createUser(Role.ADMIN);
        JsonNode session = json(postJson("/api/auth/login", Map.of("email", email.toUpperCase(), "password", PASSWORD))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").isString())
            .andExpect(jsonPath("$.expiresAt").isString())
            .andExpect(jsonPath("$.role").value("ADMIN")));

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + session.get("token").asText()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void requestsWithoutAValidTokenAreRejected() throws Exception {
        mockMvc.perform(get("/api/customers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer not-a-token"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/customers").with(request -> {
                request.addHeader("Authorization", "Basic YWRtaW5AZGVtby5sb2NhbDphZG1pbjEyMw==");
                return request;
            }))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejectedAndRepeatedFailuresLockTheAccount() throws Exception {
        String email = createUser(Role.ADMIN);
        for (int i = 0; i < 5; i++) {
            postJson("/api/auth/login", Map.of("email", email, "password", "wrong-password"))
                .andExpect(status().isUnauthorized());
        }
        postJson("/api/auth/login", Map.of("email", email, "password", PASSWORD))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void deactivatedUsersTokenStopsWorking() throws Exception {
        String email = createUser(Role.FIELD_WORKER);
        String token = TestAuth.login(mockMvc, email, PASSWORD);
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setActive(false);
        userRepository.save(user);

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("email", email, "password", PASSWORD))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void signUpCreatesTheCompanyAndLogsTheAdminIn() throws Exception {
        String email = "owner-" + UUID.randomUUID() + "@example.fi";
        JsonNode session = json(postJson("/api/auth/signup", signUp("Putki ja Lämpö Oy " + UUID.randomUUID(), "0112038-9", email))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("ADMIN"))
            .andExpect(jsonPath("$.token").isString()));

        Tenant tenant = tenantRepository.findById(session.get("tenantId").asLong()).orElseThrow();
        assertThat(tenant.getBusinessId()).isEqualTo("0112038-9");
        assertThat(tenant.getSubdomain()).startsWith("putki-ja-lampo-");

        // The new company starts empty: it cannot see the demo company's customers.
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + session.get("token").asText()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        // It starts with work types, so hours can be logged and quotes priced straight away.
        mockMvc.perform(get("/api/worktypes").header("Authorization", "Bearer " + session.get("token").asText()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].name").value("Asennustyö"));
    }

    @Test
    void signUpValidatesBusinessIdPasswordAndEmail() throws Exception {
        postJson("/api/auth/signup", signUp("Yritys " + UUID.randomUUID(), "0112038-8", "a-" + UUID.randomUUID() + "@example.fi"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Y-tunnus ei ole kelvollinen"));

        Map<String, String> shortPassword = new java.util.HashMap<>(signUp("Yritys " + UUID.randomUUID(), "0112038-9", "b-" + UUID.randomUUID() + "@example.fi"));
        shortPassword.put("password", "lyhyt");
        postJson("/api/auth/signup", shortPassword).andExpect(status().isBadRequest());

        postJson("/api/auth/signup", signUp("Yritys " + UUID.randomUUID(), "0112038-9", "admin@demo.local"))
            .andExpect(status().isConflict());
    }

    @Test
    void adminInvitesAUserWhoAcceptsAndLogsIn() throws Exception {
        String admin = createUser(Role.ADMIN);
        String invitee = "asentaja-" + UUID.randomUUID() + "@example.fi";
        JsonNode created = json(mockMvc.perform(post("/api/admin/invites")
                .with(TestAuth.as(mockMvc, admin, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("email", invitee, "firstName", "Aino", "lastName", "Asentaja", "role", "FIELD_WORKER"))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.link").isString()));
        String token = created.get("link").asText().replaceAll(".*token=", "");

        mockMvc.perform(get("/api/auth/invites/" + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(invitee))
            .andExpect(jsonPath("$.company").value("Test Company"));

        postJson("/api/auth/invites/accept", Map.of("token", token, "password", PASSWORD))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("FIELD_WORKER"))
            .andExpect(jsonPath("$.token").isString());

        // The link works once.
        postJson("/api/auth/invites/accept", Map.of("token", token, "password", PASSWORD))
            .andExpect(status().isBadRequest());
        TestAuth.login(mockMvc, invitee, PASSWORD);
    }

    @Test
    void fieldWorkersCannotInviteAndRevokedInvitesCannotBeUsed() throws Exception {
        String worker = createUser(Role.FIELD_WORKER);
        mockMvc.perform(post("/api/admin/invites")
                .with(TestAuth.as(mockMvc, worker, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"x@example.fi\",\"firstName\":\"X\",\"lastName\":\"Y\"}"))
            .andExpect(status().isForbidden());

        String admin = createUser(Role.ADMIN);
        JsonNode created = json(mockMvc.perform(post("/api/admin/invites")
                .with(TestAuth.as(mockMvc, admin, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("email", "peruttu-" + UUID.randomUUID() + "@example.fi", "firstName", "P", "lastName", "Q"))))
            .andExpect(status().isCreated()));
        mockMvc.perform(delete("/api/admin/invites/" + created.get("id").asLong())
                .with(TestAuth.as(mockMvc, admin, PASSWORD)))
            .andExpect(status().isNoContent());

        String token = created.get("link").asText().replaceAll(".*token=", "");
        postJson("/api/auth/invites/accept", Map.of("token", token, "password", PASSWORD))
            .andExpect(status().isBadRequest());
    }

    private String createUser(Role role) {
        Tenant tenant = tenantRepository.findBySubdomain("auth-test").orElseGet(() -> {
            Tenant created = new Tenant();
            created.setName("Test Company");
            created.setSubdomain("auth-test");
            return tenantRepository.save(created);
        });
        User user = new User();
        user.setTenant(tenant);
        user.setFirstName("Test");
        user.setLastName("User");
        user.setEmail("user-" + UUID.randomUUID() + "@test.local");
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        return userRepository.save(user).getEmail();
    }

    private static Map<String, String> signUp(String company, String businessId, String email) {
        return Map.of("companyName", company, "businessId", businessId, "firstName", "Olli",
            "lastName", "Omistaja", "email", email, "password", PASSWORD);
    }

    private ResultActions postJson(String path, Map<String, String> body) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body)));
    }

    private static JsonNode json(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
