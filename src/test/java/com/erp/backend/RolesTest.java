package com.erp.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;

/** What owner, office, technician and read-only users may do. */
@SpringBootTest
@AutoConfigureMockMvc
class RolesTest {

    private static final String PASSWORD = "salasana-123";
    private static final String NEW_CUSTOMER = """
        {"name": "Roolitesti Oy", "type": "COMPANY"}
        """;

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    void users() {
        // A company of its own, so other tests that count the demo company's people are unaffected.
        Tenant company = tenantRepository.findBySubdomain("roolitesti").orElseGet(() -> {
            Tenant tenant = new Tenant();
            tenant.setName("Roolitesti Oy");
            tenant.setSubdomain("roolitesti");
            return tenantRepository.save(tenant);
        });
        for (Role role : Role.values()) {
            String email = email(role);
            if (userRepository.findWithTenantByEmail(email).isPresent()) continue;
            User user = new User();
            user.setFirstName(role.name());
            user.setLastName("Testi");
            user.setEmail(email);
            user.setPassword(passwordEncoder.encode(PASSWORD));
            user.setRole(role);
            user.setTenant(company);
            userRepository.save(user);
        }
    }

    @Test
    void ownerRunsTheCompanyAccount() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").with(as(Role.OWNER))).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/invoices").with(as(Role.OWNER))).andExpect(status().isOk());
    }

    @Test
    void officeDoesOfficeWorkButNotTheCompanyAccount() throws Exception {
        mockMvc.perform(get("/api/v1/invoices").with(as(Role.OFFICE))).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/customers").with(as(Role.OFFICE))
            .contentType(MediaType.APPLICATION_JSON).content(NEW_CUSTOMER)).andExpect(status().is2xxSuccessful());
        mockMvc.perform(get("/api/v1/admin/users").with(as(Role.OFFICE))).andExpect(status().isForbidden());
    }

    @Test
    void technicianDoesFieldWorkOnly() throws Exception {
        mockMvc.perform(get("/api/v1/projects").with(as(Role.TECHNICIAN))).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/invoices").with(as(Role.TECHNICIAN))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/reports/jobs").with(as(Role.TECHNICIAN))).andExpect(status().isForbidden());
    }

    @Test
    void readOnlySeesOfficeDataButCannotChangeAnything() throws Exception {
        mockMvc.perform(get("/api/v1/invoices").with(as(Role.READ_ONLY))).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/projects").with(as(Role.READ_ONLY))).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/customers").with(as(Role.READ_ONLY))
            .contentType(MediaType.APPLICATION_JSON).content(NEW_CUSTOMER))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value("Sinulla on lukuoikeus, joten et voi muuttaa tietoja."));
        mockMvc.perform(get("/api/v1/admin/users").with(as(Role.READ_ONLY))).andExpect(status().isForbidden());
    }

    private RequestPostProcessor as(Role role) {
        return TestAuth.as(mockMvc, email(role), PASSWORD);
    }

    private static String email(Role role) {
        return "rooli-" + role.name().toLowerCase().replace('_', '-') + "@roolitesti.local";
    }
}
