package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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

import com.erp.backend.payments.StatementParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Bank statement import: camt.053 and reference payment files, matching, partial payments, repeats, office only. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class BankPaymentTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void parsesBothFormatsAndReferences() {
        List<StatementParser.Payment> camt = StatementParser.parse(camt("RF18 0000 0000 0000 0012 34", "120.50", "ARK-1", "2028-03-02").getBytes(StandardCharsets.UTF_8));
        assertThat(camt).hasSize(1);
        assertThat(camt.get(0).amount()).isEqualByComparingTo("120.50");
        assertThat(StatementParser.normalise(camt.get(0).reference())).isEqualTo("1234");
        assertThat(camt.get(0).payerName()).isEqualTo("Maija Maksaja");
        assertThat(camt.get(0).bookingDate()).isEqualTo(LocalDate.of(2028, 3, 2));

        List<StatementParser.Payment> ktl = StatementParser.parse(ktl("1234", 9_990, "AR0001", '0').getBytes(StandardCharsets.ISO_8859_1));
        assertThat(ktl).hasSize(1);
        assertThat(ktl.get(0).amount()).isEqualByComparingTo("99.90");
        assertThat(ktl.get(0).reference()).isEqualTo("1234");
        assertThat(StatementParser.parse(ktl("1234", 500, "AR0002", '1').getBytes(StandardCharsets.ISO_8859_1)).get(0).amount()).isEqualByComparingTo("-5.00");

        assertThatThrownBy(() -> StatementParser.parse("hello".getBytes(StandardCharsets.UTF_8))).isInstanceOf(IllegalArgumentException.class);
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><Document>&x;</Document>";
        assertThatThrownBy(() -> StatementParser.parse(xxe.getBytes(StandardCharsets.UTF_8))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void importMatchesPaysAndSkipsRepeats() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        JsonNode invoice = invoice(owner, 100);
        String reference = invoice.get("reference").asText();
        BigDecimal total = invoice.get("total").decimalValue();
        String u = UUID.randomUUID().toString().substring(0, 8);

        // Half first, from a camt.053 statement; an unknown reference stays unmatched.
        String half = total.divide(BigDecimal.valueOf(2)).toPlainString();
        byte[] first = (camt(reference, half, "A-" + u, "2028-03-02").replace("</Stmt>", entry("999999", "10.00", "B-" + u) + "</Stmt>")).getBytes(StandardCharsets.UTF_8);
        upload(first, "tiliote.xml", false, tech).andExpect(status().isForbidden());
        JsonNode preview = json(upload(first, "tiliote.xml", false, owner).andExpect(status().isOk()));
        assertThat(preview.get("saved").asBoolean()).isFalse();
        assertThat(preview.get("matched").asInt()).isEqualTo(1);
        assertThat(preview.get("unknown").asInt()).isEqualTo(1);
        assertThat(preview.get("rows").get(0).get("outcome").asText()).isEqualTo("PARTIAL");
        assertThat(invoiceStatus(owner, invoice.get("id").asLong())).isNotEqualTo("PAID");

        JsonNode saved = json(upload(first, "tiliote.xml", true, owner).andExpect(status().isOk()));
        assertThat(saved.get("saved").asBoolean()).isTrue();
        JsonNode afterHalf = find(owner, invoice.get("id").asLong());
        assertThat(afterHalf.get("paidAmount").decimalValue()).isEqualByComparingTo(half);
        assertThat(afterHalf.get("status").asText()).isNotEqualTo("PAID");

        // The same file again changes nothing.
        JsonNode again = json(upload(first, "tiliote.xml", true, owner));
        assertThat(again.get("duplicates").asInt()).isEqualTo(2);
        assertThat(find(owner, invoice.get("id").asLong()).get("paidAmount").decimalValue()).isEqualByComparingTo(half);

        // The rest from a reference payment file pays the invoice.
        long cents = total.subtract(new BigDecimal(half)).movePointRight(2).longValueExact();
        JsonNode rest = json(upload(ktl(reference, cents, "K" + u, '0').getBytes(StandardCharsets.ISO_8859_1), "viitteet.txt", true, owner).andExpect(status().isOk()));
        assertThat(rest.get("rows").get(0).get("outcome").asText()).isEqualTo("PAID");
        JsonNode paid = find(owner, invoice.get("id").asLong());
        assertThat(paid.get("status").asText()).isEqualTo("PAID");
        assertThat(paid.get("paidOn").asText()).isEqualTo("2028-03-05");

        JsonNode unmatched = json(call(HttpMethod.GET, "/api/v1/invoices/payments/unmatched", null, owner).andExpect(status().isOk()));
        boolean listed = false;
        for (JsonNode r : unmatched) if ("999999".equals(r.get("reference").asText())) listed = true;
        assertThat(listed).isTrue();
    }

    private JsonNode invoice(String owner, int price) throws Exception {
        long customer = json(call(HttpMethod.POST, "/api/v1/customers", Map.of("name", "Maksaja " + UUID.randomUUID().toString().substring(0, 6), "email", "m@example.fi"), owner)).get("id").asLong();
        long id = json(call(HttpMethod.POST, "/api/v1/invoices/drafts", Map.of("customerId", customer), owner).andExpect(status().isOk())).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/invoices/" + id + "/lines", Map.of("kind", "LABOUR", "description", "Työ", "quantity", 1, "unitPrice", price), owner).andExpect(status().isOk());
        return json(call(HttpMethod.POST, "/api/v1/invoices/" + id + "/finish", null, owner).andExpect(status().isOk()));
    }

    private JsonNode find(String owner, long id) throws Exception {
        for (JsonNode i : json(call(HttpMethod.GET, "/api/v1/invoices", null, owner))) if (i.get("id").asLong() == id) return i;
        throw new AssertionError("invoice " + id + " missing");
    }

    private String invoiceStatus(String owner, long id) throws Exception {
        return find(owner, id).get("status").asText();
    }

    static String camt(String reference, String amount, String archive, String date) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.053.001.02\"><BkToCstmrStmt><Stmt>"
            + entry(reference, amount, archive).replace("2028-03-02", date) + "</Stmt></BkToCstmrStmt></Document>";
    }

    static String entry(String reference, String amount, String archive) {
        return "<Ntry><Amt Ccy=\"EUR\">" + amount + "</Amt><CdtDbtInd>CRDT</CdtDbtInd><Sts>BOOK</Sts><BookgDt><Dt>2028-03-02</Dt></BookgDt>"
            + "<AcctSvcrRef>" + archive + "</AcctSvcrRef><NtryDtls><TxDtls><RltdPties><Dbtr><Nm>Maija Maksaja</Nm></Dbtr></RltdPties>"
            + "<RmtInf><Strd><CdtrRefInf><Ref>" + reference + "</Ref></CdtrRefInf></Strd></RmtInf></TxDtls></NtryDtls></Ntry>"
            // A debit on the same statement is ignored.
            + "<Ntry><Amt Ccy=\"EUR\">5.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><BookgDt><Dt>2028-03-02</Dt></BookgDt></Ntry>";
    }

    /** A reference payment file with one payment booked 5.3.2028 (90-character records). */
    static String ktl(String reference, long cents, String archive, char correction) {
        String header = "0" + " ".repeat(89);
        String rec = "3" + pad("12345600000785", 14) + "280305" + "280305" + pad(archive, 16) + lpad(reference, 20, '0')
            + pad("MAKSAJA M", 12) + "1" + "A" + lpad(Long.toString(cents), 10, '0') + correction + "A" + " ";
        return header + "\r\n" + rec + "\r\n" + "9" + " ".repeat(89) + "\r\n";
    }

    private static String pad(String s, int n) {
        return (s + " ".repeat(n)).substring(0, n);
    }

    private static String lpad(String s, int n, char c) {
        return String.valueOf(c).repeat(Math.max(0, n - s.length())) + s;
    }

    private ResultActions upload(byte[] bytes, String name, boolean save, String token) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.multipart("/api/v1/invoices/payments/import")
            .file(new MockMultipartFile("file", name, MediaType.APPLICATION_OCTET_STREAM_VALUE, bytes))
            .param("save", String.valueOf(save)).header("Authorization", "Bearer " + token));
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
