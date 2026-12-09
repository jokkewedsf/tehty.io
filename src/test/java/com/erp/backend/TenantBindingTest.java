package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TenantBindingTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aTenantHeaderCannotSwitchCompanies() throws Exception {
        // A brand-new company claims to be the demo company (id 1) in the header: it still sees only its own data.
        String newCompany = mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyName\":\"Uusi " + java.util.UUID.randomUUID() + "\",\"businessId\":\"0112038-9\","
                    + "\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\"h" + java.util.UUID.randomUUID() + "@example.fi\","
                    + "\"password\":\"salasana-123\"}"))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        String token = com.jayway.jsonpath.JsonPath.read(newCompany, "$.token");
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + token).header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void customersComeFromTheLoggedInUsersCompany() throws Exception {
        mockMvc.perform(get("/api/customers")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").exists());
    }

    @Test
    void theSiteWorksWhenReachedThroughAPublicHostName() throws Exception {
        // On Render the host is e.g. kentta.onrender.com; nothing may treat "kentta" as a company.
        mockMvc.perform(get("/actuator/health").header("Host", "kentta.onrender.com"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/login").header("Host", "kentta.onrender.com")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"admin@demo.local\",\"password\":\"admin123\"}"))
            .andExpect(status().isOk());
    }
}
