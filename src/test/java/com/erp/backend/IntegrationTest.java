package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.integrations.FinvoiceReader;
import com.erp.backend.tenancy.TenantScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Integrations: cards and roles, Finvoice batches out (each invoice once), Finvoice e-invoices in with order matching, API credentials. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class IntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void invoicesGoOutAsFinvoiceOncePerSystem() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode cards = json(call(HttpMethod.GET, "/api/v1/integrations", null, owner).andExpect(status().isOk()));
        assertThat(cards.toString()).contains("Procountor", "Netvisor", "Fennoa", "Easor", "Visma Fivaldi", "Maventa");
        call(HttpMethod.GET, "/api/v1/integrations", null, technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/integrations/netvisor/invoices.zip", null, owner).andExpect(status().isConflict());

        call(HttpMethod.PUT, "/api/v1/integrations/netvisor", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        var first = call(HttpMethod.POST, "/api/v1/integrations/netvisor/invoices.zip", null, owner).andExpect(status().isOk()).andReturn().getResponse();
        int count = Integer.parseInt(first.getHeader("X-Invoice-Count"));
        assertThat(count).isGreaterThan(0);
        List<String> files = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(first.getContentAsByteArray()))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                files.add(entry.getName());
                String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                assertThat(xml).contains("<Finvoice Version=\"3.0\"", "<SellerPartyIdentifier>", "<InvoiceTotalVatIncludedAmount AmountCurrencyIdentifier=\"EUR\">",
                    "<EpiRemittanceInfoIdentifier IdentificationSchemeName=\"SPY\">");
                // 25.5 % VAT, or 0 % with code AE for a reverse-charge invoice made by another test.
                assertThat(xml.contains("<VatRatePercent>25,5</VatRatePercent>") || xml.contains("<VatCode>AE</VatCode>")).isTrue();
                // What we write, a Finvoice reader reads back.
                FinvoiceReader.Read back = FinvoiceReader.read(xml.getBytes(StandardCharsets.UTF_8));
                assertThat(back.invoiceNumber()).isNotBlank();
                assertThat(back.netAmount().add(back.vatAmount())).isEqualByComparingTo(back.totalAmount());
            }
        }
        assertThat(files).hasSize(count).allMatch((f) -> f.startsWith("lasku-") && f.endsWith(".xml"));

        // Only new invoices next time; another system gets its own copy.
        call(HttpMethod.POST, "/api/v1/integrations/netvisor/invoices.zip", null, owner).andExpect(status().isConflict());
        call(HttpMethod.POST, "/api/v1/integrations/netvisor/invoices.zip?all=true", null, owner).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/integrations/procountor", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        assertThat(call(HttpMethod.POST, "/api/v1/integrations/procountor/invoices.zip", null, owner).andExpect(status().isOk())
            .andReturn().getResponse().getHeader("X-Invoice-Count")).isEqualTo(String.valueOf(count));
        JsonNode log = json(call(HttpMethod.GET, "/api/v1/integrations/transfers", null, owner));
        assertThat(log.toString()).contains("\"provider\":\"NETVISOR\"", "\"direction\":\"OUT\"", "\"status\":\"DONE\"");
    }

    @Test
    void supplierEInvoicesBecomePurchaseInvoicesLinkedToOrders() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        call(HttpMethod.PUT, "/api/v1/integrations/maventa", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Verkkolasku " + unique(), "clientName", "Asiakas Oy"), owner)).get("id").asLong();
        JsonNode order = json(call(HttpMethod.POST, "/api/v1/projects/" + job + "/purchase-orders", Map.of("supplierName", "LVI-Tukku Oy",
            "supplierEmail", "tukku-" + unique() + "@example.fi", "lines", List.of(Map.of("description", "Venttiili", "quantity", 2, "unitPrice", 10))), owner));
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/purchase-orders/" + order.get("id").asLong() + "/send", null, owner).andExpect(status().isOk());
        String number = "F-" + unique();
        String xml = finvoice(number, order.get("number").asText());

        JsonNode imported = json(upload("maventa", "lasku.xml", xml, owner).andExpect(status().isOk()));
        assertThat(imported.get("invoiceNumber").asText()).isEqualTo(number);
        assertThat(imported.get("netAmount").asDouble()).isEqualTo(20.0);
        assertThat(imported.get("orderLinked").asBoolean()).isTrue();
        JsonNode orders = json(call(HttpMethod.GET, "/api/v1/projects/" + job + "/purchase-orders", null, owner));
        assertThat(orders.get(0).get("purchaseInvoiceId").asLong()).isEqualTo(imported.get("purchaseInvoiceId").asLong());

        upload("maventa", "lasku.xml", xml, owner).andExpect(status().isBadRequest());
        upload("maventa", "rikki.xml", "<html>ei lasku</html>", owner).andExpect(status().isBadRequest());
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><Finvoice><InvoiceNumber>&e;</InvoiceNumber></Finvoice>";
        upload("maventa", "xxe.xml", xxe, owner).andExpect(status().isBadRequest());
        JsonNode log = json(call(HttpMethod.GET, "/api/v1/integrations/transfers", null, owner));
        assertThat(log.toString()).contains("Yhdistetty tilaukseen", "\"status\":\"FAILED\"");
        assertThat(log.toString()).doesNotContain("root:");
    }

    @Test
    void apiCredentialsNeedYritysAreEncryptedAndOnlyTheOwnerConnects() throws Exception {
        String unique = unique();
        String token = json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Rajapinta " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "rajapinta-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
        Map<String, Object> api = Map.of("mode", "API", "credentials", Map.of("apiKey", "salainen-avain-123", "companyId", "42"));
        call(HttpMethod.PUT, "/api/v1/integrations/fennoa", api, token).andExpect(status().isPaymentRequired());
        call(HttpMethod.PUT, "/api/v1/billing/plan", Map.of("plan", "YRITYS"), token).andExpect(status().isOk());
        call(HttpMethod.PUT, "/api/v1/integrations/fennoa", Map.of("mode", "API", "credentials", Map.of()), token).andExpect(status().isBadRequest());
        JsonNode card = json(call(HttpMethod.PUT, "/api/v1/integrations/fennoa", api, token).andExpect(status().isOk()));
        assertThat(card.get("mode").asText()).isEqualTo("API");
        assertThat(card.get("hasCredentials").asBoolean()).isTrue();
        assertThat(card.toString()).doesNotContain("salainen");
        String stored = TenantScope.asSystem(() -> jdbc.queryForObject(
            "select credentials_encrypted from integration_connections where provider = 'FENNOA' order by id desc limit 1", String.class));
        assertThat(stored).startsWith("v1:").doesNotContain("salainen");
        call(HttpMethod.PUT, "/api/v1/integrations/nonsense", Map.of("mode", "FILE"), token).andExpect(status().isNotFound());
        call(HttpMethod.DELETE, "/api/v1/integrations/fennoa", null, token).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/integrations", null, token)).toString()).doesNotContain("\"hasCredentials\":true");
    }

    @Test
    void customersKeepTheirEInvoiceAddress() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        JsonNode customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Verkkolaskuttaja " + unique() + " Oy", "businessId", "0112038-9",
            "einvoiceAddress", "0037 01120389", "einvoiceOperator", "e204503"), owner).andExpect(status().isOk()));
        assertThat(customer.get("einvoiceAddress").asText()).isEqualTo("003701120389");
        assertThat(customer.get("einvoiceOperator").asText()).isEqualTo("E204503");
        call(HttpMethod.PUT, "/api/v1/customers/" + customer.get("id").asLong(), Map.of("name", "X", "einvoiceAddress", "ei kelpaa!"), owner)
            .andExpect(status().isBadRequest());
    }

    @Test
    void approvedHoursGoToPayrollAsCsv() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Palkka " + unique(), "clientName", "Asiakas Oy"), owner)).get("id").asLong();
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        long approved = json(call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2027-03-02",
            "startTime", "08:00", "endTime", "10:30", "breakMinutes", 0), owner).andExpect(status().isOk())).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2027-03-03",
            "startTime", "08:00", "endTime", "09:00", "breakMinutes", 0), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/timesheets/approve", Map.of("ids", List.of(approved)), owner).andExpect(status().isOk());

        call(HttpMethod.POST, "/api/v1/integrations/mepco/payroll.csv?from=2027-03-01&to=2027-03-31", null, owner).andExpect(status().isConflict());
        call(HttpMethod.PUT, "/api/v1/integrations/mepco", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/integrations/mepco/payroll.csv?from=2027-03-01&to=2027-06-30", null, owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/integrations/mepco/invoices.zip", null, owner).andExpect(status().isBadRequest());
        var response = call(HttpMethod.POST, "/api/v1/integrations/mepco/payroll.csv?from=2027-03-01&to=2027-03-31", null, owner)
            .andExpect(status().isOk()).andReturn().getResponse();
        String csv = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\ufeffHenkilönumero;Henkilö;");
        assertThat(csv).contains("2.3.2027;2,50;").doesNotContain("3.3.2027");
        assertThat(response.getHeader("X-Rows")).isEqualTo("1");
        assertThat(response.getHeader("X-Unapproved")).isEqualTo("1");
        assertThat(json(call(HttpMethod.GET, "/api/v1/integrations/transfers", null, owner)).toString()).contains("\"entityType\":\"PAYROLL\"", "hyväksymättä 1");
    }

    // ---- helpers ----

    private static String finvoice(String number, String order) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Finvoice Version="3.0">
              <SellerPartyDetails><SellerPartyIdentifier>0112038-9</SellerPartyIdentifier><SellerOrganisationName>LVI-Tukku Oy</SellerOrganisationName></SellerPartyDetails>
              <InvoiceDetails>
                <InvoiceTypeCode>INV01</InvoiceTypeCode><InvoiceNumber>%s</InvoiceNumber><InvoiceDate Format="CCYYMMDD">20261201</InvoiceDate>
                <OrderIdentifier>%s</OrderIdentifier>
                <InvoiceTotalVatExcludedAmount AmountCurrencyIdentifier="EUR">20,00</InvoiceTotalVatExcludedAmount>
                <InvoiceTotalVatAmount AmountCurrencyIdentifier="EUR">5,10</InvoiceTotalVatAmount>
                <InvoiceTotalVatIncludedAmount AmountCurrencyIdentifier="EUR">25,10</InvoiceTotalVatIncludedAmount>
                <PaymentTermsDetails><InvoiceDueDate Format="CCYYMMDD">20261215</InvoiceDueDate></PaymentTermsDetails>
              </InvoiceDetails>
              <InvoiceRow><ArticleName>Venttiili</ArticleName><DeliveredQuantity QuantityUnitCode="kpl">2</DeliveredQuantity>
                <UnitPriceAmount AmountCurrencyIdentifier="EUR">10,00</UnitPriceAmount><RowVatExcludedAmount AmountCurrencyIdentifier="EUR">20,00</RowVatExcludedAmount></InvoiceRow>
            </Finvoice>
            """.formatted(number, order).strip();
    }

    private ResultActions upload(String provider, String name, String xml, String token) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.multipart("/api/v1/integrations/" + provider + "/purchase-invoices")
            .file(new MockMultipartFile("file", name, "application/xml", xml.getBytes(StandardCharsets.UTF_8))).header("Authorization", "Bearer " + token));
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private static JsonNode json(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.isEmpty() ? JSON.nullNode() : JSON.readTree(body);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
