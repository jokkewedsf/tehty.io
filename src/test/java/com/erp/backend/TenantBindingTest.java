package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TenantBindingTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void mismatchedTenantHeaderIsRejected() throws Exception {
        mockMvc.perform(get("/api/customers")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "999"))
            .andExpect(status().isForbidden());
    }

    @Test
    void missingTenantHeaderUsesTheAuthenticatedUsersTenant() throws Exception {
        mockMvc.perform(get("/api/customers")
                .with(httpBasic("admin@demo.local", "admin123")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").exists());
    }
}
