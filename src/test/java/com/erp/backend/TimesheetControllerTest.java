package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TimesheetControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldCreateTimesheetAndExposeProjectProfitability() throws Exception {
        mockMvc.perform(post("/api/timesheets")
                .with(httpBasic("admin@demo.local", "admin123"))
                .with(csrf())
                .header("X-Tenant-Id", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":2,\"projectId\":1,\"workTypeId\":1,\"workDate\":\"2026-09-10\",\"startTime\":\"08:00:00\",\"endTime\":\"12:00:00\",\"breakMinutes\":30,\"description\":\"Asennus\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalHours").value(3.5));

        mockMvc.perform(get("/api/projects/1/profitability")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.projectId").value(1))
            .andExpect(jsonPath("$.actualHours").value(3.5));
    }
}
