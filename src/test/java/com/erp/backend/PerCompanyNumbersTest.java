package com.erp.backend;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.InvoiceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Invoice numbers and product codes are unique within a company, not across all companies. */
@SpringBootTest
@AutoConfigureMockMvc
class PerCompanyNumbersTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Test
    void twoCompaniesCanStockTheSameProductCodeButOneCompanyCannotRepeatIt() throws Exception {
        String first = signUp();
        String second = signUp();
        String sku = "ONNINEN-" + UUID.randomUUID().toString().substring(0, 8);

        createMaterial(first, sku).andExpect(status().isOk());
        createMaterial(second, sku).andExpect(status().isOk());
        createMaterial(first, sku)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Tuotekoodi " + sku + " on jo käytössä"));
    }

    @Test
    void everyCompanyStartsItsOwnInvoiceNumbering() {
        Invoice first = invoiceRepository.save(invoiceService.build(company(), null, null, BigDecimal.TEN, BigDecimal.ZERO, InvoiceStatus.DRAFT));
        Invoice second = invoiceRepository.save(invoiceService.build(company(), null, null, BigDecimal.TEN, BigDecimal.ZERO, InvoiceStatus.DRAFT));
        assertThat(first.getNumber()).isEqualTo("L-1041");
        assertThat(second.getNumber()).isEqualTo("L-1041");
    }

    private Tenant company() {
        Tenant tenant = new Tenant();
        tenant.setName("Numerot " + UUID.randomUUID());
        tenant.setSubdomain("numerot-" + UUID.randomUUID());
        tenant.setBusinessId("0112038-9");
        tenant.setIban("FI2112345600000785");
        return tenantRepository.save(tenant);
    }

    private org.springframework.test.web.servlet.ResultActions createMaterial(String token, String sku) throws Exception {
        return mockMvc.perform(post("/api/materials").header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("name", "Putki", "sku", sku, "category", "LVI",
                "purchasePrice", 1, "salesPrice", 2, "vat", 25.5, "stockQuantity", 10, "reorderPoint", 1))));
    }

    private String signUp() throws Exception {
        String body = mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of(
                    "companyName", "Numerot " + UUID.randomUUID(), "businessId", "0112038-9",
                    "firstName", "Olli", "lastName", "Omistaja",
                    "email", "olli-" + UUID.randomUUID() + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body).get("token").asText();
    }
}
