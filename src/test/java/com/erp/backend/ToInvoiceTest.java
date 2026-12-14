package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The job list's "Laskutettava" tab: jobs with hours or materials not yet invoiced. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ToInvoiceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void jobWithUnbilledHoursIsListedUntilBilled() throws Exception {
        String owner = TestAuth.login(mockMvc, "admin@demo.local", "admin123");
        String tech = TestAuth.login(mockMvc, "field@demo.local", "field123");
        long job = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Laskutettava", "clientName", "X"), owner)).get("id").asLong();
        assertThat(json(call(HttpMethod.GET, "/api/v1/projects/to-invoice", null, owner)).toString()).doesNotContain("," + job + ",", "[" + job + ",", "," + job + "]", "[" + job + "]");
        long workType = json(call(HttpMethod.GET, "/api/v1/worktypes", null, owner)).get(0).get("id").asLong();
        call(HttpMethod.POST, "/api/v1/timesheets", Map.of("projectId", job, "workTypeId", workType, "workDate", "2028-06-01",
            "startTime", "08:00", "endTime", "10:00", "breakMinutes", 0), owner).andExpect(status().isOk());
        assertThat(ids(owner)).contains(job);
        call(HttpMethod.GET, "/api/v1/projects/to-invoice", null, tech).andExpect(status().isForbidden());
        call(HttpMethod.POST, "/api/v1/projects/" + job + "/mark-billed", null, owner).andExpect(status().isOk());
        assertThat(ids(owner)).doesNotContain(job);
    }

    private java.util.List<Long> ids(String token) throws Exception {
        java.util.List<Long> out = new java.util.ArrayList<>();
        for (JsonNode n : json(call(HttpMethod.GET, "/api/v1/projects/to-invoice", null, token).andExpect(status().isOk()))) out.add(n.asLong());
        return out;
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
