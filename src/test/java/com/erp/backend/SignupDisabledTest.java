package com.erp.backend;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** A company's own server (Oma palvelin) runs one company: public sign-up is off there. */
@SpringBootTest(properties = {"app.signup.enabled=false", "app.email.send-interval=PT1H"})
@AutoConfigureMockMvc
class SignupDisabledTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void signUpIsRefusedWhenTurnedOff() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content("{\"companyName\":\"Ei Oy\",\"businessId\":\"0112038-9\",\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\"ei@example.fi\",\"password\":\"salasana-123\"}"))
            .andExpect(status().isForbidden());
        // Existing users still log in.
        TestAuth.login(mockMvc, "admin@demo.local", "admin123");
    }
}
