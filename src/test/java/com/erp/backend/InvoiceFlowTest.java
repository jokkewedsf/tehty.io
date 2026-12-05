package com.erp.backend;

import com.erp.backend.enums.CustomerType;
import com.erp.backend.services.InvoiceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InvoiceFlowTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InvoiceService invoiceService;

    @Test
    void privateCustomerInvoiceCarriesHouseholdCreditAndMarkPaidPersists() throws Exception {
        String projects = mockMvc.perform(get("/api/projects")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(projects, "$[?(@.name == 'Terassin vesieristys')].id");
        int projectId = ids.get(0).intValue();

        String created = mockMvc.perform(post("/api/projects/" + projectId + "/invoices")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerType").value(CustomerType.PRIVATE.name()))
            .andExpect(jsonPath("$.sellerBusinessId").value("2481563-4"))
            .andExpect(jsonPath("$.reference").exists())
            .andExpect(jsonPath("$.vat").exists())
            .andReturn().getResponse().getContentAsString();

        assertThat(created).contains("\"householdCredit\"");

        mockMvc.perform(get("/api/invoices")
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk());

        int invoiceId = ((Number) JsonPath.read(created, "$.id")).intValue();
        mockMvc.perform(post("/api/invoices/" + invoiceId + "/mark-paid")
                .with(httpBasic("admin@demo.local", "admin123"))
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Tenant-Id", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAID"));

        assertThat(invoiceService.findById(1L, (long) invoiceId).getStatus().name()).isEqualTo("PAID");
    }
}
