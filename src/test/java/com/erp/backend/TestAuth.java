package com.erp.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Logs in through the real login endpoint and sends the returned bearer token. */
final class TestAuth {

    private static final ObjectMapper JSON = new ObjectMapper();

    private TestAuth() {
    }

    static RequestPostProcessor as(MockMvc mockMvc, String email, String password) {
        String token = login(mockMvc, email, password);
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    static String login(MockMvc mockMvc, String email, String password) {
        try {
            String body = mockMvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(JSON.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            return JSON.readTree(body).get("token").asText();
        } catch (Exception e) {
            throw new IllegalStateException("Login failed for " + email, e);
        }
    }
}
