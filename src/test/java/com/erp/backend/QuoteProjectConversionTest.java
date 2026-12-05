package com.erp.backend;

import com.erp.backend.entities.Quote;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.services.QuoteCalculationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class QuoteProjectConversionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private QuoteCalculationService quoteCalculationService;

    @Autowired
    private QuoteRepository quoteRepository;

    @Test
    void acceptedQuoteShouldConvertToProjectWithQuoteTotalAsBudget() throws Exception {
        Quote quote = quoteCalculationService.createQuote(1L, "Conversion Client", "Kitchen renovation", "A-100", 2, 8, null);
        quote.setStatus(QuoteStatus.ACCEPTED);
        quoteRepository.save(quote);

        mockMvc.perform(post("/api/quotes/{quoteId}/convert-to-project", quote.getId())
                .with(httpBasic("admin@demo.local", "admin123"))
                .header("X-Tenant-Id", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Kitchen renovation project\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Kitchen renovation project"))
            .andExpect(jsonPath("$.clientName").value("Conversion Client"))
            .andExpect(jsonPath("$.budget").value(634.78));
    }
}
