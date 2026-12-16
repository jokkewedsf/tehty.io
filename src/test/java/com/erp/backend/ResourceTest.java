package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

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

/** Kalusto: the office keeps equipment and vehicles; field workers book them on jobs; overlapping bookings are refused. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
@AutoConfigureMockMvc
class ResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    void bookingsDoNotOverlap() throws Exception {
        String owner = signUp();
        String tech = invite(owner, "TECHNICIAN");
        JsonNode lift = json(call(HttpMethod.POST, "/api/v1/resources", Map.of("name", "Henkilönostin", "kind", "EQUIPMENT", "identifier", "HN-12"), owner)
            .andExpect(status().isOk()));
        call(HttpMethod.POST, "/api/v1/resources", Map.of("name", "Auto", "kind", "BOAT"), owner).andExpect(status().isBadRequest());
        call(HttpMethod.POST, "/api/v1/resources", Map.of("name", "Oma"), tech).andExpect(status().isForbidden());
        long a = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Julkisivu", "clientName", "As Oy"), owner)).get("id").asLong();
        long b = json(call(HttpMethod.POST, "/api/v1/projects", Map.of("name", "Katto", "clientName", "As Oy"), owner)).get("id").asLong();
        long id = lift.get("id").asLong();

        JsonNode booked = json(call(HttpMethod.POST, "/api/v1/projects/" + a + "/resource-bookings",
            Map.of("resourceId", id, "startDate", "2028-05-02", "endDate", "2028-05-04", "note", "Nouto aamulla"), tech).andExpect(status().isOk()));
        assertThat(booked.get("resourceName").asText()).isEqualTo("Henkilönostin");
        assertThat(booked.get("createdByName").asText()).isEqualTo("Asen Taja");
        String clash = call(HttpMethod.POST, "/api/v1/projects/" + b + "/resource-bookings", Map.of("resourceId", id, "startDate", "2028-05-04", "endDate", "2028-05-06"), owner)
            .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(clash).contains("Julkisivu").contains("2.5.").contains("4.5.");
        call(HttpMethod.POST, "/api/v1/projects/" + b + "/resource-bookings", Map.of("resourceId", id, "startDate", "2028-05-05", "endDate", "2028-05-06"), owner)
            .andExpect(status().isOk());
        call(HttpMethod.POST, "/api/v1/projects/" + b + "/resource-bookings", Map.of("resourceId", id, "startDate", "2028-05-09", "endDate", "2028-05-08"), owner)
            .andExpect(status().isBadRequest());

        assertThat(json(call(HttpMethod.GET, "/api/v1/resources/bookings?from=2028-05-01&to=2028-05-31", null, tech)).size()).isEqualTo(2);
        assertThat(json(call(HttpMethod.GET, "/api/v1/resources/bookings?projectId=" + a, null, owner)).size()).isEqualTo(1);
        call(HttpMethod.DELETE, "/api/v1/resources/bookings/" + booked.get("id").asLong(), null, tech).andExpect(status().isNoContent());
        assertThat(json(call(HttpMethod.GET, "/api/v1/resources/bookings?projectId=" + a, null, owner)).size()).isZero();

        // Another company sees nothing.
        String other = signUp();
        assertThat(json(call(HttpMethod.GET, "/api/v1/resources", null, other)).size()).isZero();
        call(HttpMethod.POST, "/api/v1/projects/" + a + "/resource-bookings", Map.of("resourceId", id, "startDate", "2028-06-01", "endDate", "2028-06-01"), other)
            .andExpect(status().isNotFound());
    }

    private String signUp() throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(Map.of("companyName", "Kalusto " + u + " Oy", "businessId", "0112038-9",
                    "firstName", "Aa", "lastName", "Bb", "email", "kalusto-" + u + "@example.fi", "password", "salasana-123"))))
            .andExpect(status().isCreated())).get("token").asText();
    }

    private String invite(String owner, String role) throws Exception {
        String u = UUID.randomUUID().toString().substring(0, 8);
        JsonNode invite = json(call(HttpMethod.POST, "/api/v1/admin/invites", Map.of("email", "asentaja-" + u + "@example.fi",
            "firstName", "Asen", "lastName", "Taja", "role", role), owner).andExpect(status().isCreated()));
        String token = invite.get("link").asText().replaceAll(".*token=", "");
        return json(mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/invites/accept").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("token", token, "password", "salasana-123")))).andExpect(status().isCreated())).get("token").asText();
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
