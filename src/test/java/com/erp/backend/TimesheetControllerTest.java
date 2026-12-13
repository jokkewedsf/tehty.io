package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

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
        // Other tests also log hours on demo job 1, so compare with the hours before this entry.
        double before = new com.fasterxml.jackson.databind.ObjectMapper().readTree(mockMvc.perform(get("/api/projects/1/profitability")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123")))
            .andReturn().getResponse().getContentAsString()).get("actualHours").asDouble();
        mockMvc.perform(post("/api/timesheets")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":2,\"projectId\":1,\"workTypeId\":1,\"workDate\":\"2026-09-10\",\"startTime\":\"08:00:00\",\"endTime\":\"12:00:00\",\"breakMinutes\":30,\"description\":\"Asennus\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalHours").value(3.5));

        mockMvc.perform(get("/api/projects/1/profitability")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.projectId").value(1))
            .andExpect(jsonPath("$.actualHours").value(before + 3.5));
    }

    @Test
    void shouldRejectZeroLengthEntryButAcceptOneMinute() throws Exception {
        // The field timer rounds a same-minute stop up to one minute; the backend keeps
        // rejecting entries with no working time, as the browser demo store does.
        mockMvc.perform(post("/api/timesheets")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":2,\"projectId\":1,\"workTypeId\":1,\"workDate\":\"2026-12-13\",\"startTime\":\"08:51\",\"endTime\":\"08:51\",\"breakMinutes\":0,\"description\":\"Työmaakirjaus\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Lopetusajan pitää olla aloituksen jälkeen ja tauon mahtua työaikaan"));

        mockMvc.perform(post("/api/timesheets")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":2,\"projectId\":1,\"workTypeId\":1,\"workDate\":\"2026-12-13\",\"startTime\":\"08:51\",\"endTime\":\"08:52\",\"breakMinutes\":0,\"description\":\"Työmaakirjaus\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalHours").value(0.02));
    }

    @Test
    void shouldReadEndTimeOfMidnightAsEndOfDay() throws Exception {
        // The field timer splits work across midnight; the first day's entry ends at 00:00.
        mockMvc.perform(post("/api/timesheets")
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":2,\"projectId\":1,\"workTypeId\":1,\"workDate\":\"2026-12-12\",\"startTime\":\"22:30\",\"endTime\":\"00:00\",\"breakMinutes\":0,\"description\":\"Työmaakirjaus\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalHours").value(1.5));
    }
}
