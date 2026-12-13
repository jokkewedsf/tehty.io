package com.erp.backend;

import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** /api/v1 is the versioned API; the unversioned /api paths stay as an alias. */
@SpringBootTest
@AutoConfigureMockMvc
class ApiVersionTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void versionedAndUnversionedPathsReachTheSameHandler() throws Exception {
        String v1 = mockMvc.perform(get("/api/v1/customers").with(TestAuth.as(mockMvc, "admin@demo.local", "admin123")))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/customers").with(TestAuth.as(mockMvc, "admin@demo.local", "admin123")))
            .andExpect(status().isOk())
            .andExpect(content().json(v1));
    }

    @Test
    void securityRulesApplyToTheVersionedPaths() throws Exception {
        mockMvc.perform(get("/api/v1/auth/health")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/customers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/users").with(TestAuth.as(mockMvc, "field@demo.local", "field123")))
            .andExpect(status().isForbidden());
    }

    @Test
    void openApiDescriptionIsPublished() throws Exception {
        mockMvc.perform(get("/api/v1/openapi.json"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.openapi").exists())
            .andExpect(jsonPath("$.paths", hasKey("/api/v1/customers")));
    }
}
