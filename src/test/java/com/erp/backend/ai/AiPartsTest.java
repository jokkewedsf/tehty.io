package com.erp.backend.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Pricing, the second schema check and the provider's configured state, without Spring. */
class AiPartsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void pricesTokensInMicroDollarsAndEuros() {
        AiPricing pricing = new AiPricing(new BigDecimal("0.92"));
        assertThat(pricing.costMicroUsd("claude-opus-5-5", 1_000_000, 0, 0, 0)).isEqualTo(4_000_000);
        assertThat(pricing.costMicroUsd("claude-opus-5-5", 0, 1000, 10_000, 0)).isEqualTo(20_000 + 2_000);
        // An unknown model (for example a fallback) is priced high rather than free.
        assertThat(pricing.costMicroUsd("claude-something-new", 1000, 0, 0, 0)).isEqualTo(10_000);
        assertThat(pricing.toEur(1_000_000)).isEqualByComparingTo("0.92");
        assertThat(pricing.eurToMicroUsd(new BigDecimal("0.92"))).isEqualTo(1_000_000);
    }

    @Test
    void schemaCheckFindsWrongShapes() throws Exception {
        var schema = JSON.readTree("""
            {"type":"object","properties":{"a":{"type":"string"},"n":{"type":"number"},"e":{"type":"string","enum":["x","y"]},
             "list":{"type":"array","items":{"type":"object","properties":{"t":{"type":"string"}},"required":["t"],"additionalProperties":false}}},
             "required":["a","n","e","list"],"additionalProperties":false}""");
        assertThat(AiSchemaCheck.problems(schema, JSON.readTree("{\"a\":\"\",\"n\":1.5,\"e\":\"x\",\"list\":[{\"t\":\"ok\"}]}"))).isEmpty();
        assertThat(AiSchemaCheck.problems(schema, JSON.readTree("{\"a\":1,\"n\":\"1\",\"e\":\"z\",\"list\":[{}],\"extra\":true}")))
            .containsExactlyInAnyOrder("$.a ei ole tekstiä", "$.n ei ole luku", "$.e ei ole sallittu arvo", "$.list[0].t puuttuu",
                "$.extra ei kuulu luonnokseen");
    }

    @Test
    void providerWithoutKeyIsNotConfigured() {
        assertThat(new ClaudeProvider("", "", 30).configured()).isFalse();
        assertThat(new ClaudeProvider(" key ", "", 30).configured()).isTrue();
    }
}
