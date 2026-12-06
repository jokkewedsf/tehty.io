package com.erp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PortalFlowTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void customerCanOpenASharedQuoteWithoutLoggingInAndAcceptIt() throws Exception {
        mockMvc.perform(get("/api/portal/demo-kallio"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quote.quoteNumber").value("TAR-2408"))
            .andExpect(jsonPath("$.quote.status").value("SENT"))
            .andExpect(jsonPath("$.quote.vat").exists());

        mockMvc.perform(post("/api/portal/demo-kallio/respond")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"ACCEPTED\",\"name\":\"Aino Kallio\",\"comment\":\"Sopii ensi viikolle\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quote.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.quote.responseName").value("Aino Kallio"))
            .andExpect(jsonPath("$.quote.respondedAt").exists());

        mockMvc.perform(get("/api/quotes")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.quoteNumber == 'TAR-2408')].status", hasItem("ACCEPTED")));
    }
}
