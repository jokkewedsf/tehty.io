package com.erp.backend;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Too many login attempts from one address are refused for the rest of the minute. */
@SpringBootTest(properties = {"app.rate-limit.enabled=true", "app.rate-limit.login-per-minute=3"})
@AutoConfigureMockMvc
class RateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void loginsBeyondTheLimitAreRefusedWithRetryAfter() throws Exception {
        String body = "{\"email\": \"ei-ole@example.fi\", \"password\": \"väärä-salasana\"}";
        // The limiter counts per clock minute: start well inside one, or the count resets halfway.
        long intoMinute = System.currentTimeMillis() % 60_000;
        if (intoMinute > 50_000) Thread.sleep(60_000 - intoMinute + 200);
        for (int attempt = 0; attempt < 3; attempt++) {
            mockMvc.perform(post("/api/v1/auth/login").with(from("203.0.113.7")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/auth/login").with(from("203.0.113.7")).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isTooManyRequests())
            .andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.message").value("Liian monta pyyntöä. Yritä hetken kuluttua uudelleen."));
        // Another address, and other endpoints, are not affected.
        mockMvc.perform(post("/api/v1/auth/login").with(from("203.0.113.8")).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/health").with(from("203.0.113.7"))).andExpect(status().isOk());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor from(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
