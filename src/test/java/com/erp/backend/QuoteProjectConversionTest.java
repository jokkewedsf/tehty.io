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
        Quote quote = quoteCalculationService.createQuote(1L, new QuoteCalculationService.QuoteRequest(
            null, "Conversion Client", "Kitchen renovation", null, new java.math.BigDecimal("8"), java.util.List.of(), null));
        quote.setStatus(QuoteStatus.ACCEPTED);
        quoteRepository.save(quote);

        mockMvc.perform(post("/api/quotes/{quoteId}/convert-to-project", quote.getId())
                .with(TestAuth.as(mockMvc, "admin@demo.local", "admin123"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Kitchen renovation project\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Kitchen renovation project"))
            .andExpect(jsonPath("$.clientName").value("Conversion Client"))
            .andExpect(jsonPath("$.budget").value(quote.getTotalAmount().doubleValue()));
    }
}
