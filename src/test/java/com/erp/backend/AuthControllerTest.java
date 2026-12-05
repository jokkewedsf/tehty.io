package com.erp.backend;

import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.User;
import com.erp.backend.enums.Role;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        Tenant tenant = tenantRepository.findBySubdomain("demo")
            .orElseGet(() -> {
                Tenant newTenant = new Tenant();
                newTenant.setName("Demo Tenant");
                newTenant.setSubdomain("demo");
                return tenantRepository.save(newTenant);
            });

        userRepository.findByEmail("login@test.local").ifPresentOrElse(
            existing -> {
                existing.setPassword(passwordEncoder.encode("secret123"));
                existing.setTenant(tenant);
                userRepository.save(existing);
            },
            () -> {
                User user = new User();
                user.setTenant(tenant);
                user.setFirstName("Login");
                user.setLastName("User");
                user.setEmail("login@test.local");
                user.setPassword(passwordEncoder.encode("secret123"));
                user.setRole(Role.ADMIN);
                userRepository.save(user);
            }
        );
    }

    @Test
    void loginShouldAuthenticateValidUser() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"login@test.local\",\"password\":\"secret123\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").doesNotExist())
            .andExpect(jsonPath("$.userId").exists())
            .andExpect(jsonPath("$.tenantId").exists())
            .andExpect(jsonPath("$.email").value("login@test.local"))
            .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void anonymousRegisterIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyName\":\"Uusi\",\"tenantSubdomain\":\"uusi\",\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\"new@example.com\",\"password\":\"secret123\"}"))
            .andExpect(status().isUnauthorized());
    }
}
