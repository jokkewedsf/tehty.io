package com.erp.backend;

import com.erp.backend.services.FinnishBusinessId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FinnishBusinessIdTest {

    @Test
    void acceptsValidIdsAndRejectsWrongCheckDigitsAndFormats() {
        assertThat(FinnishBusinessId.isValid("0112038-9")).isTrue();
        assertThat(FinnishBusinessId.isValid(" 0112038-9 ")).isTrue();
        assertThat(FinnishBusinessId.isValid("0112038-8")).isFalse();
        assertThat(FinnishBusinessId.isValid("01120389")).isFalse();
        assertThat(FinnishBusinessId.isValid("112038-9")).isFalse();
        assertThat(FinnishBusinessId.isValid(null)).isFalse();
    }
}
