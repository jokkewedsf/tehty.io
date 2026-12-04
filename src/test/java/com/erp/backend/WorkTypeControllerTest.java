package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WorkTypeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldCreateAndListWorkTypesForTenant() throws Exception {
        mockMvc.perform(post("/api/worktypes")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asennustyö\",\"hourlyRate\":\"58.50\",\"billable\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Asennustyö"));

        mockMvc.perform(get("/api/worktypes")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").exists());
    }
}
