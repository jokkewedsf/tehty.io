package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.erp.backend.jobs.ProjectDetails;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The job card from Jobi's project form, and what its fields do: work type limit, buyer reference, purchase reference. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ProjectDetailsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void detailsAreKeptCheckedAndUsed() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String u = UUID.randomUUID().toString().substring(0, 6);
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Oskarintie " + u), owner)).get("id").asLong();
        JsonNode types = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner));
        long allowedType = types.get(0).get("id").asLong();
        long otherType = types.get(1).get("id").asLong();
        long me = json(call(HttpMethod.GET, "/api/v1/technicians", null, owner)).get(0).get("id").asLong();

        Map<String, Object> details = new HashMap<>(Map.of("contractValue", 15000, "projectNumber", "AS-" + u, "deliveryDate", "2027-05-31",
            "buyerReference", "Tilaus " + u, "purchaseReference", "OST-" + u, "allowedWorkTypes", List.of(allowedType),
            "trackingCodes", List.of(Map.of("name", "Kustannuspaikka", "value", "120")), "foremanId", me,
            "contactPhone", "040 065 6451", "contactEmail", "joni@example.fi"));
        details.put("purchaseMarginPercent", 20);
        details.put("marginMethod", "MARGIN");
        JsonNode job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Konesaumakatto " + u, "clientName", "Oskarintie", "customerId", customer,
            "details", details), owner).andExpect(status().isOk()));
        long jobId = job.get("id").asLong();
        JsonNode d = job.get("details");
        assertThat(d.get("contractValue").decimalValue()).isEqualByComparingTo("15000");
        assertThat(d.get("deliveryDate").asText()).isEqualTo("2027-05-31");
        assertThat(d.get("allowedWorkTypes").get(0).asLong()).isEqualTo(allowedType);
        assertThat(d.get("trackingCodes").get(0).get("value").asText()).isEqualTo("120");
        assertThat(d.get("foremanId").asLong()).isEqualTo(me);

        // Wrong values are refused; a purchase reference belongs to one job only; leaving details out keeps them.
        call(HttpMethod.PUT, "/api/v1/projects/" + jobId, Map.of("details", Map.of("contactEmail", "ei")), owner).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/projects/" + jobId, Map.of("details", Map.of("trackingCodes", List.of(Map.of("name", "Ilman arvoa")))), owner).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, "/api/v1/projects/" + jobId, Map.of("details", Map.of("allowedWorkTypes", List.of(999999))), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Toinen " + u, "clientName", "X", "details", Map.of("purchaseReference", "ost-" + u)), owner)
            .andExpect(status().isConflict());
        JsonNode kept = json(call(HttpMethod.PUT, "/api/v1/projects/" + jobId, Map.of("description", "Katon uusiminen"), owner).andExpect(status().isOk()));
        assertThat(kept.get("details").get("projectNumber").asText()).isEqualTo("AS-" + u);

        // Työlajien rajaus: hours only with the allowed work type.
        Map<String, Object> hours = new HashMap<>(Map.of("projectId", jobId, "workTypeId", otherType, "workDate", "2027-05-03",
            "startTime", "08:00", "endTime", "12:00", "breakMinutes", 0));
        call(HttpMethod.POST, "/api/v1/timesheets", hours, owner).andExpect(status().isBadRequest());
        hours.put("workTypeId", allowedType);
        call(HttpMethod.POST, "/api/v1/timesheets", hours, owner).andExpect(status().isOk());

        // Laskutusviite goes on the job's invoice.
        JsonNode draft = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer, "projectId", jobId), owner).andExpect(status().isOk()));
        assertThat(draft.get("buyerReference").asText()).isEqualTo("Tilaus " + u);

        // Ostolaskuviite: an e-invoice carrying it is booked to the job.
        call(HttpMethod.PUT, "/api/v1/integrations/maventa", Map.of("mode", "FILE"), owner).andExpect(status().isOk());
        JsonNode imported = json(upload("maventa", finvoice("F-" + u, "OST-" + u), owner).andExpect(status().isOk()));
        assertThat(imported.get("message").asText()).contains("Kohdistettu työlle " + job.get("code").asText());
        JsonNode purchases = json(call(HttpMethod.GET, "/api/v1/projects/" + jobId + "/purchases", null, owner));
        assertThat(purchases.toString()).contains("F-" + u);

        // Clearing: empty texts and lists, negative numbers.
        JsonNode cleared = json(call(HttpMethod.PUT, "/api/v1/projects/" + jobId, Map.of("details", Map.of("allowedWorkTypes", List.of(), "contractValue", -1,
            "buyerReference", "", "foremanId", 0)), owner).andExpect(status().isOk()));
        assertThat(cleared.get("details").get("allowedWorkTypes").size()).isZero();
        assertThat(cleared.get("details").get("contractValue").isNull()).isTrue();
        assertThat(cleared.get("details").get("foremanId").isNull()).isTrue();
    }

    @Test
    void marginFromTheSalesPriceIsTheMatchingMarkup() {
        assertThat(ProjectDetails.asMarkup(new BigDecimal("20"), "MARGIN")).isEqualByComparingTo("25");
        assertThat(ProjectDetails.asMarkup(new BigDecimal("50"), "MARGIN")).isEqualByComparingTo("100");
        assertThat(ProjectDetails.asMarkup(new BigDecimal("20"), "MARKUP")).isEqualByComparingTo("20");
        assertThat(ProjectDetails.asMarkup(null, "MARGIN")).isNull();
    }

    private static String finvoice(String number, String order) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Finvoice Version="3.0">
              <SellerPartyDetails><SellerPartyIdentifier>0112038-9</SellerPartyIdentifier><SellerOrganisationName>Peltituote Oy</SellerOrganisationName></SellerPartyDetails>
              <InvoiceDetails>
                <InvoiceTypeCode>INV01</InvoiceTypeCode><InvoiceNumber>%s</InvoiceNumber><InvoiceDate Format="CCYYMMDD">20270510</InvoiceDate>
                <OrderIdentifier>%s</OrderIdentifier>
                <InvoiceTotalVatExcludedAmount AmountCurrencyIdentifier="EUR">400,00</InvoiceTotalVatExcludedAmount>
                <InvoiceTotalVatAmount AmountCurrencyIdentifier="EUR">102,00</InvoiceTotalVatAmount>
                <InvoiceTotalVatIncludedAmount AmountCurrencyIdentifier="EUR">502,00</InvoiceTotalVatIncludedAmount>
                <PaymentTermsDetails><InvoiceDueDate Format="CCYYMMDD">20270524</InvoiceDueDate></PaymentTermsDetails>
              </InvoiceDetails>
              <InvoiceRow><ArticleName>Konesaumapelti</ArticleName><DeliveredQuantity QuantityUnitCode="m2">40</DeliveredQuantity>
                <UnitPriceAmount AmountCurrencyIdentifier="EUR">10,00</UnitPriceAmount><RowVatExcludedAmount AmountCurrencyIdentifier="EUR">400,00</RowVatExcludedAmount></InvoiceRow>
            </Finvoice>
            """.formatted(number, order).strip();
    }

    private ResultActions upload(String provider, String xml, String token) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.multipart("/api/v1/integrations/" + provider + "/purchase-invoices")
            .file(new MockMultipartFile("file", "lasku.xml", "application/xml", xml.getBytes(StandardCharsets.UTF_8))).header("Authorization", "Bearer " + token));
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
}
