package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The import wizard: analyse, preview, import, update by business ID / name / SKU, saved mappings, rollback, roles. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ImportTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void customersArePreviewedImportedUpdatedAndRolledBack() throws Exception {
        String owner = signUp();
        String u = unique();
        String csv = "Asiakas;Y-tunnus;Sähköposti;Puh;Osoite;Tyyppi\n"
            + "As Oy Koivikko " + u + ";0112038-9;Isannointi@Example.fi;040 123 4567;Koivukuja 3, 33100 Tampere;\n"
            + "Matti Virtanen " + u + ";;matti@example.fi;050 765 4321;Rantatie 9, 00100 Helsinki;yksityinen\n"
            + "Rikki Oy " + u + ";1234567-8;ei-osoite;12;;\n"
            + "as oy koivikko " + u + ";0112038-9;;;;\n";
        JsonNode analysis = json(step("customers", "analyse", csv, null, null, owner).andExpect(status().isOk()));
        assertThat(analysis.get("rowCount").asInt()).isEqualTo(4);
        assertThat(analysis.get("suggestedFrom").asText()).isEqualTo("AUTO");
        Map<String, Integer> mapping = JSON.convertValue(analysis.get("suggested"), JSON.getTypeFactory().constructMapType(Map.class, String.class, Integer.class));
        assertThat(mapping).containsEntry("name", 0).containsEntry("businessId", 1).containsEntry("email", 2).containsEntry("phone", 3)
            .containsEntry("address", 4).containsEntry("type", 5);

        JsonNode preview = json(step("customers", "preview", csv, mapping, null, owner).andExpect(status().isOk()));
        assertThat(preview.get("create").asInt()).isEqualTo(2);
        assertThat(preview.get("error").asInt()).isEqualTo(1);
        assertThat(preview.get("duplicate").asInt()).isEqualTo(1);
        JsonNode bad = preview.get("rows").get(2);
        assertThat(bad.get("line").asInt()).isEqualTo(4);
        assertThat(bad.get("messages").toString()).contains("Y-tunnus", "Sähköposti", "Puhelinnumero");
        JsonNode first = preview.get("rows").get(0).get("values");
        assertThat(first.get("phone").asText()).isEqualTo("+358 40 1234567");
        assertThat(first.get("email").asText()).isEqualTo("isannointi@example.fi");
        assertThat(first.get("address").asText()).isEqualTo("Koivukuja 3, 33100 Tampere");
        assertThat(first.get("city").asText()).isEqualTo("Tampere");
        assertThat(first.get("type").asText()).isEqualTo("COMPANY");
        assertThat(preview.get("rows").get(1).get("values").get("type").asText()).isEqualTo("PRIVATE");

        JsonNode batch = json(step("customers", "commit", csv, mapping, "Oma asiakasrekisteri", owner).andExpect(status().isCreated()));
        assertThat(batch.get("created").asInt()).isEqualTo(2);
        assertThat(batch.get("errors").asInt()).isEqualTo(1);
        assertThat(customerNames(owner)).contains("As Oy Koivikko " + u, "Matti Virtanen " + u).doesNotContain("Rikki Oy " + u);

        // Same headers again: the saved mapping is used, and changes update the existing customers.
        String changed = "Asiakas;Y-tunnus;Sähköposti;Puh;Osoite;Tyyppi\n"
            + "As Oy Koivikko " + u + ";0112038-9;uusi@example.fi;040 123 4567;Koivukuja 3, 33100 Tampere;\n"
            + "MATTI  VIRTANEN " + u + ";;;;;\n"
            + "Uusi Asiakas " + u + ";;;;;\n";
        JsonNode again = json(step("customers", "analyse", changed, null, null, owner));
        assertThat(again.get("suggestedFrom").asText()).isEqualTo("SAVED:Oma asiakasrekisteri");
        JsonNode second = json(step("customers", "preview", changed, mapping, null, owner));
        assertThat(second.get("update").asInt()).isEqualTo(2);
        assertThat(second.get("create").asInt()).isEqualTo(1);
        assertThat(second.get("rows").get(0).get("changedFields").toString()).contains("Sähköposti");
        JsonNode secondBatch = json(step("customers", "commit", changed, mapping, null, owner).andExpect(status().isCreated()));
        assertThat(customer(owner, "As Oy Koivikko " + u).get("email").asText()).isEqualTo("uusi@example.fi");
        // Empty cells never erase existing data.
        assertThat(customer(owner, "MATTI  VIRTANEN " + u).get("phone").asText()).isEqualTo("+358 50 7654321");

        // A customer that is already used (here on a quote request) is kept when its import is undone.
        long uusi = customer(owner, "Uusi Asiakas " + u).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/quotes/requests", Map.of("customerId", uusi, "clientName", "Uusi Asiakas " + u, "title", "Kylpyhuone"), owner)
            .andExpect(status().is2xxSuccessful());
        JsonNode undone = json(call(HttpMethod.POST, "/api/v1/imports/" + secondBatch.get("id").asLong() + "/rollback", null, owner).andExpect(status().isOk()));
        assertThat(undone.get("status").asText()).isEqualTo("ROLLED_BACK");
        assertThat(undone.get("rollbackNote").asText()).contains("Palautettu 2", "jätetty 1");
        assertThat(customer(owner, "As Oy Koivikko " + u).get("email").asText()).isEqualTo("isannointi@example.fi");
        assertThat(customer(owner, "Matti Virtanen " + u)).isNotNull();
        call(HttpMethod.POST, "/api/v1/imports/" + secondBatch.get("id").asLong() + "/rollback", null, owner).andExpect(status().isConflict());

        // The first import's own customers go away when it is undone.
        call(HttpMethod.POST, "/api/v1/imports/" + batch.get("id").asLong() + "/rollback", null, owner).andExpect(status().isOk());
        assertThat(customerNames(owner)).doesNotContain("As Oy Koivikko " + u, "Matti Virtanen " + u);
        JsonNode history = json(call(HttpMethod.GET, "/api/v1/imports", null, owner));
        assertThat(history).hasSize(2);
    }

    @Test
    void priceListUpdatesMaterialsBySku() throws Exception {
        String owner = signUp();
        String u = unique();
        String first = "LVI-numero;Nimitys;Nettohinta;Ovh;Alv\nA-" + u + ";Palloventtiili DN20;12,40;18,90;25,5 %\nB-" + u + ";Liitin 15 mm;1,10;2,00;0,255\n";
        Map<String, Integer> mapping = Map.of("sku", 0, "name", 1, "purchasePrice", 2, "salesPrice", 3, "vat", 4);
        json(step("materials", "commit", first, mapping, null, owner).andExpect(status().isCreated()));
        JsonNode material = materials(owner).stream().filter((m) -> m.get("sku").asText().equals("A-" + u)).findFirst().orElseThrow();
        assertThat(material.get("salesPrice").asDouble()).isEqualTo(18.90);

        String next = "LVI-numero;Nimitys;Nettohinta;Ovh;Alv\na-" + u + ";Palloventtiili DN20;13,00;19,90;25,5\nB-" + u + ";Liitin 15 mm;1,10;2,00;25,5\nC-" + u + ";Uusi tuote;5;9;\n"
            + "D-" + u + ";;5;x;\n";
        JsonNode preview = json(step("materials", "preview", next, mapping, null, owner));
        assertThat(preview.get("update").asInt()).isEqualTo(1);
        assertThat(preview.get("unchanged").asInt()).isEqualTo(1);
        assertThat(preview.get("create").asInt()).isEqualTo(1);
        assertThat(preview.get("error").asInt()).isEqualTo(1);
        assertThat(preview.get("rows").get(0).get("changedFields").toString()).contains("Ostohinta", "Myyntihinta");
        JsonNode batch = json(step("materials", "commit", next, mapping, null, owner).andExpect(status().isCreated()));
        long count = materials(owner).stream().filter((m) -> m.get("sku").asText().toLowerCase().startsWith("a-" + u)).count();
        assertThat(count).isEqualTo(1);
        assertThat(materials(owner).stream().filter((m) -> m.get("sku").asText().equals("A-" + u)).findFirst().orElseThrow().get("salesPrice").asDouble()).isEqualTo(19.90);

        call(HttpMethod.POST, "/api/v1/imports/" + batch.get("id").asLong() + "/rollback", null, owner).andExpect(status().isOk());
        assertThat(materials(owner).stream().filter((m) -> m.get("sku").asText().equals("A-" + u)).findFirst().orElseThrow().get("salesPrice").asDouble()).isEqualTo(18.90);
        assertThat(materials(owner).stream().anyMatch((m) -> m.get("sku").asText().equals("C-" + u))).isFalse();
    }

    @Test
    void rolesCompaniesMappingsAndTemplatesAreChecked() throws Exception {
        String owner = signUp();
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        String csv = "Nimi\nAsiakas " + unique() + "\n";
        step("customers", "analyse", csv, null, null, technician).andExpect(status().isForbidden());
        step("nonsense", "analyse", csv, null, null, owner).andExpect(status().isNotFound());
        step("customers", "preview", csv, Map.of("email", 0), null, owner).andExpect(status().isBadRequest());
        Map<String, Integer> twice = new HashMap<>(Map.of("name", 0, "notes", 0));
        step("customers", "preview", csv, twice, null, owner).andExpect(status().isBadRequest());
        step("customers", "preview", csv, Map.of("name", 5), null, owner).andExpect(status().isBadRequest());

        JsonNode batch = json(step("customers", "commit", csv, Map.of("name", 0), "Pelkkä nimi", owner).andExpect(status().isCreated()));
        String other = signUp();
        call(HttpMethod.POST, "/api/v1/imports/" + batch.get("id").asLong() + "/rollback", null, other).andExpect(status().isNotFound());
        assertThat(json(call(HttpMethod.GET, "/api/v1/imports", null, other))).isEmpty();
        JsonNode saved = json(step("customers", "analyse", csv, null, null, owner)).get("saved");
        assertThat(saved.get(0).get("name").asText()).isEqualTo("Pelkkä nimi");
        call(HttpMethod.DELETE, "/api/v1/imports/mappings/" + saved.get(0).get("id").asLong(), null, other).andExpect(status().isNotFound());
        call(HttpMethod.DELETE, "/api/v1/imports/mappings/" + saved.get(0).get("id").asLong(), null, owner).andExpect(status().isNoContent());

        var template = mockMvc.perform(MockMvcRequestBuilders.get("/api/v1/imports/templates/materials").header("Authorization", "Bearer " + owner))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(template.getHeader("Content-Disposition")).contains("hinnasto-pohja.csv");
        assertThat(new String(template.getContentAsByteArray(), StandardCharsets.UTF_8)).startsWith("﻿Tuotekoodi;Nimi");
    }

    // ---- helpers ----

    private ResultActions step(String kind, String step, String csv, Map<String, Integer> mapping, String saveAs, String token) throws Exception {
        var request = MockMvcRequestBuilders.multipart("/api/v1/imports/" + kind + "/" + step)
            .file(new MockMultipartFile("file", "tuonti.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)));
        if (mapping != null) request.param("mapping", JSON.writeValueAsString(mapping));
        if (saveAs != null) request.param("saveAs", saveAs);
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private List<String> customerNames(String token) throws Exception {
        List<String> names = new java.util.ArrayList<>();
        json(call(HttpMethod.GET, "/api/v1/customers", null, token)).forEach((c) -> names.add(c.get("name").asText()));
        return names;
    }

    private JsonNode customer(String token, String name) throws Exception {
        for (JsonNode c : json(call(HttpMethod.GET, "/api/v1/customers", null, token))) if (c.get("name").asText().equalsIgnoreCase(name)) return c;
        return null;
    }

    private List<JsonNode> materials(String token) throws Exception {
        List<JsonNode> list = new java.util.ArrayList<>();
        json(call(HttpMethod.GET, "/api/v1/materials", null, token)).forEach(list::add);
        return list;
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Tuonti " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "tuonti-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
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
