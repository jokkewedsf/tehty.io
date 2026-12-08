package com.erp.backend;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.InvoiceStatus;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.FinnishIban;
import com.erp.backend.services.InvoiceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CompanyDetailsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PASSWORD = "salasana-123";
    /** Example IBAN from Finnish banking documentation; checksum-valid. */
    private static final String IBAN = "FI21 1234 5600 0007 85";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private TenantRepository tenantRepository;

    @Test
    void adminSavesCompanyDetailsAndEveryoneCanReadThem() throws Exception {
        String token = signUp();
        Map<String, Object> details = details();

        mockMvc.perform(put("/api/admin/company").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(details)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.iban").value(IBAN))
            .andExpect(jsonPath("$.address").value("Teollisuuskatu 7, 33100 Tampere"))
            .andExpect(jsonPath("$.paymentTerms").value("21 päivää netto"));

        mockMvc.perform(get("/api/company").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("laskutus@virta.example"))
            .andExpect(jsonPath("$.bic").value("NDEAFIHH"))
            .andExpect(jsonPath("$.paymentTermDays").value(21));
    }

    @Test
    void fieldWorkersCannotChangeCompanyDetails() throws Exception {
        mockMvc.perform(put("/api/admin/company")
                .with(TestAuth.as(mockMvc, "field@demo.local", "field123"))
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(details())))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/company").with(TestAuth.as(mockMvc, "field@demo.local", "field123")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Nordic Service Oy"));
    }

    @Test
    void invalidDetailsAreRejectedWithAReason() throws Exception {
        String token = signUp();
        assertRejected(token, "iban", "FI21 1234 5600 0007 86", "Tilinumero ei ole kelvollinen suomalainen IBAN");
        assertRejected(token, "postalCode", "3310", "Postinumerossa on oltava 5 numeroa");
        assertRejected(token, "businessId", "0112038-8", "Y-tunnus ei ole kelvollinen");
        assertRejected(token, "paymentTermDays", 120, "Maksuehdon on oltava 0–90 päivää");
        assertRejected(token, "bic", "NDEA", "BIC-tunnus ei ole kelvollinen");
        assertRejected(token, "name", " ", "Yrityksen nimi puuttuu");
    }

    @Test
    void invoiceKeepsTheSellerDetailsItWasIssuedWith() {
        Tenant tenant = new Tenant();
        tenant.setName("Snapshot Oy " + UUID.randomUUID());
        tenant.setSubdomain("snapshot-" + UUID.randomUUID());
        tenant.setBusinessId("0112038-9");
        tenant.setStreetAddress("Teollisuuskatu 7");
        tenant.setPostalCode("33100");
        tenant.setCity("Tampere");
        tenant.setIban(FinnishIban.compact(IBAN));
        tenant.setPaymentTermDays(30);
        tenant = tenantRepository.save(tenant);

        Invoice invoice = invoiceService.build(tenant, null, null, new BigDecimal("100.00"), BigDecimal.ZERO, InvoiceStatus.DRAFT);
        assertThat(invoice.getDueDate()).isEqualTo(LocalDate.now().plusDays(30));
        assertThat(invoice.getPaymentTerms()).isEqualTo("30 päivää netto");
        assertThat(invoice.getSellerAddress()).isEqualTo("Teollisuuskatu 7, 33100 Tampere");
        assertThat(invoice.getSellerIban()).isEqualTo("FI2112345600000785");

        tenant.setStreetAddress("Uusi katu 1");
        tenant.setIban(null);
        assertThat(invoice.getSellerAddress()).isEqualTo("Teollisuuskatu 7, 33100 Tampere");
        assertThat(invoice.getSellerIban()).isEqualTo("FI2112345600000785");
    }

    @Test
    void companyWithoutABankAccountCannotInvoice() {
        Tenant tenant = new Tenant();
        tenant.setName("Ei tiliä Oy " + UUID.randomUUID());
        tenant.setSubdomain("ei-tilia-" + UUID.randomUUID());
        tenant.setBusinessId("0112038-9");
        Tenant saved = tenantRepository.save(tenant);

        assertThatThrownBy(() -> invoiceService.build(saved, null, null, BigDecimal.TEN, BigDecimal.ZERO, InvoiceStatus.DRAFT))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Lisää yrityksen tilinumero asetuksiin ennen laskutusta");
    }

    @Test
    void ibanHelperChecksAndFormats() {
        assertThat(FinnishIban.isValid(IBAN)).isTrue();
        assertThat(FinnishIban.isValid("FI0600000000000000")).isTrue();
        assertThat(FinnishIban.isValid("FI2112345600000786")).isFalse();
        assertThat(FinnishIban.isValid("SE4550000000058398257466")).isFalse();
        assertThat(FinnishIban.format("fi2112345600000785")).isEqualTo(IBAN);
    }

    private void assertRejected(String token, String field, Object value, String message) throws Exception {
        Map<String, Object> details = details();
        details.put(field, value);
        mockMvc.perform(put("/api/admin/company").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(details)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(message));
    }

    private Map<String, Object> details() {
        Map<String, Object> details = new HashMap<>();
        details.put("name", "Putkiliike Virta Oy " + UUID.randomUUID());
        details.put("businessId", "0112038-9");
        details.put("streetAddress", "Teollisuuskatu 7");
        details.put("postalCode", "33100");
        details.put("city", "Tampere");
        details.put("email", "laskutus@virta.example");
        details.put("phone", "040 123 4567");
        details.put("iban", IBAN);
        details.put("bic", "ndeafihh");
        details.put("paymentTermDays", 21);
        return details;
    }

    private String signUp() throws Exception {
        String body = mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of(
                    "companyName", "Virta " + UUID.randomUUID(), "businessId", "0112038-9",
                    "firstName", "Olli", "lastName", "Omistaja",
                    "email", "olli-" + UUID.randomUUID() + "@example.fi", "password", PASSWORD))))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        JsonNode session = JSON.readTree(body);
        return session.get("token").asText();
    }
}
