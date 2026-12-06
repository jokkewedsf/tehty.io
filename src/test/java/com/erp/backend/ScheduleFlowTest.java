package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ScheduleFlowTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void shouldListTechniciansAndPersistASchedule() throws Exception {
        mockMvc.perform(get("/api/technicians")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4));

        mockMvc.perform(get("/api/projects/1")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.technicianId").value(2))
            .andExpect(jsonPath("$.visitStatus").value("SCHEDULED"));

        mockMvc.perform(put("/api/projects/2/schedule")
                .with(httpBasic("admin@demo.local", "admin123"))
                .with(csrf())
                .header("X-Tenant-Id", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"technicianId\":3,\"scheduledStart\":\"2026-12-08T09:00:00\",\"scheduledEnd\":\"2026-12-08T11:30:00\",\"visitStatus\":\"SCHEDULED\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.technicianId").value(3))
            .andExpect(jsonPath("$.scheduledEnd").value("2026-12-08T11:30:00"));

        mockMvc.perform(put("/api/projects/2/sheet")
                .with(httpBasic("admin@demo.local", "admin123"))
                .with(csrf())
                .header("X-Tenant-Id", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"visitStatus\":\"ON_SITE\",\"fieldNotes\":\"Sulake vaihdettu\",\"checklist\":[{\"id\":\"suojaus\",\"label\":\"Suojaukset paikallaan\",\"done\":true}]}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.visitStatus").value("ON_SITE"))
            .andExpect(jsonPath("$.fieldNotes").value("Sulake vaihdettu"))
            .andExpect(jsonPath("$.checklist[0].done").value(true));
    }
}
