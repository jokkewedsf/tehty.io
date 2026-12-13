package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Forms on jobs: built-in and company templates, filling field by field, checks, completing, roles. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class FormsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

    @Autowired private MockMvc mockMvc;

    @Test
    void pressureTestIsFilledCheckedAndCompleted() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = newJob(owner, "Painekoetyö " + unique());
        JsonNode templates = json(call(HttpMethod.GET, "/api/v1/form-templates", null, owner).andExpect(status().isOk()));
        assertThat(templates.toString()).contains("builtin:painekoe", "builtin:kosteusmittaus", "builtin:kayttoonotto", "builtin:kattoraportti");

        JsonNode form = json(call(HttpMethod.POST, path(job, "forms"), Map.of("templateKey", "builtin:painekoe"), technician).andExpect(status().isCreated()));
        long id = form.get("id").asLong();
        assertThat(form.get("missing").size()).isGreaterThan(3);

        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("system", "Kaukolämpö"), technician).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("testPressure", "kymmenen"), technician).andExpect(status().isBadRequest());
        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("nope", "x"), technician).andExpect(status().isBadRequest());
        call(HttpMethod.POST, path(job, "forms/" + id + "/complete"), null, technician).andExpect(status().isBadRequest());

        Map<String, Object> values = new HashMap<>();
        values.put("system", "Käyttövesi");
        values.put("medium", "Vesi");
        values.put("testPressure", "10,5");
        values.put("duration", 30);
        values.put("pressureStart", 10.5);
        values.put("pressureEnd", "10,4");
        values.put("leaks", false);
        values.put("approved", true);
        JsonNode saved = json(call(HttpMethod.PUT, path(job, "forms/" + id), values, technician).andExpect(status().isOk()));
        assertThat(saved.get("values").get("testPressure").asDouble()).isEqualTo(10.5);
        assertThat(saved.get("missing")).isEmpty();

        // Photos must be the job's own files.
        long photo = json(mockMvc.perform(MockMvcRequestBuilders.multipart(path(job, "files")).file(new MockMultipartFile("file", "mittari.png", "image/png", PNG))
            .param("folder", "Lomakkeet").header("Authorization", "Bearer " + technician)).andExpect(status().isCreated())).get("id").asLong();
        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("photos", List.of(photo)), technician).andExpect(status().isOk());
        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("photos", List.of(photo + 99999)), technician).andExpect(status().isBadRequest());

        JsonNode done = json(call(HttpMethod.POST, path(job, "forms/" + id + "/complete"), null, technician).andExpect(status().isOk()));
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        call(HttpMethod.PUT, path(job, "forms/" + id), Map.of("notes", "jälkikäteen"), technician).andExpect(status().isConflict());
        call(HttpMethod.DELETE, path(job, "forms/" + id), null, technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, path(job, "forms/" + id + "/reopen"), null, technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, path(job, "forms/" + id + "/reopen"), null, owner).andExpect(status().isOk());

        JsonNode hub = json(call(HttpMethod.GET, path(job, "hub"), null, owner));
        assertThat(hub.get("formsTotal").asInt()).isEqualTo(1);
        assertThat(hub.get("formsDone").asInt()).isZero();
    }

    @Test
    void companyTemplatesAreTheCompanysOwn() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String technician = TestAuth.login(mockMvc, "field@demo.local", "field123");
        Map<String, Object> template = Map.of("name", "Ilmanvaihdon säätö " + unique(), "fields", List.of(
            Map.of("type", "heading", "label", "Mittaukset"),
            Map.of("type", "number", "label", "Tuloilma", "unit", "l/s", "required", true),
            Map.of("type", "choice", "label", "Kanava", "options", List.of("Tulo", "Poisto"))));
        call(HttpMethod.POST, "/api/v1/form-templates", template, technician).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/form-templates", Map.of("name", "Rikki", "fields", List.of(Map.of("type", "choice", "label", "Yksi", "options", List.of("A")))), owner)
            .andExpect(status().isBadRequest());
        JsonNode made = json(call(HttpMethod.POST, "/api/v1/form-templates", template, owner).andExpect(status().isCreated()));
        String key = made.get("key").asText();
        assertThat(key).startsWith("company:");

        long job = newJob(owner, "Ilmanvaihto " + unique());
        JsonNode form = json(call(HttpMethod.POST, path(job, "forms"), Map.of("templateKey", key), technician).andExpect(status().isCreated()));
        assertThat(form.get("fields").size()).isEqualTo(3);

        String other = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/form-templates", null, other)).toString()).doesNotContain(key);
        long otherJob = newJob(other, "Vieras työ");
        call(HttpMethod.POST, path(otherJob, "forms"), Map.of("templateKey", key), other).andExpect(status().isNotFound());

        // Archiving hides the template but keeps forms made with it.
        call(HttpMethod.DELETE, "/api/v1/form-templates/" + key.substring(8), null, owner).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/form-templates", null, owner)).toString()).doesNotContain(key);
        assertThat(json(call(HttpMethod.GET, path(job, "forms"), null, owner))).hasSize(1);
    }

    private long newJob(String token, String name) throws Exception {
        return json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", name, "clientName", "Asiakas Oy"), token)
            .andExpect(status().is2xxSuccessful())).get("id").asLong();
    }

    private static String path(long job, String rest) {
        return "/api/v1/projects/" + job + "/" + rest;
    }

    private String signUp() throws Exception {
        String unique = unique();
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Lomake " + unique + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "lomake-" + unique + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions call(HttpMethod method, String path, Object body, String token) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path).header("Authorization", "Bearer " + token);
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
