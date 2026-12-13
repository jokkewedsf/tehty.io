package com.erp.backend.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Turns token counts into money. Prices are US dollars per million tokens (Anthropic's list prices,
 * December 2026); a dollar per million tokens is a micro-dollar per token, so costs are kept in
 * micro-dollars. Limits are shown in euros at app.ai.eur-per-usd.
 */
@Component
public class AiPricing {

    /** input, output, cache read, cache write (5 minute). */
    record Price(double input, double output, double cacheRead, double cacheWrite) {
    }

    private static final Map<String, Price> PRICES = Map.of(
        "claude-opus-5-5", new Price(4.00, 20.00, 0.20, 5.00),
        "claude-opus-5", new Price(5.00, 25.00, 0.50, 6.25),
        "claude-opus-4-8", new Price(5.00, 25.00, 0.50, 6.25),
        "claude-sonnet-5-5", new Price(2.00, 10.00, 0.10, 2.50),
        "claude-sonnet-5", new Price(2.00, 10.00, 0.20, 2.50),
        "claude-haiku-5-5", new Price(0.10, 0.50, 0.01, 0.125),
        "claude-fable-5-2", new Price(8.00, 40.00, 0.20, 10.00));

    /** Used for a model not in the table (for example a fallback model): priced like the most expensive. */
    private static final Price UNKNOWN = new Price(10.00, 50.00, 1.00, 12.50);

    private final BigDecimal eurPerUsd;

    public AiPricing(@Value("${app.ai.eur-per-usd:0.92}") BigDecimal eurPerUsd) {
        this.eurPerUsd = eurPerUsd;
    }

    public long costMicroUsd(String model, long input, long output, long cacheRead, long cacheWrite) {
        Price price = model == null ? UNKNOWN : PRICES.getOrDefault(model, UNKNOWN);
        return Math.round(input * price.input() + output * price.output() + cacheRead * price.cacheRead()
            + cacheWrite * price.cacheWrite());
    }

    public BigDecimal toEur(long microUsd) {
        return BigDecimal.valueOf(microUsd).multiply(eurPerUsd).divide(BigDecimal.valueOf(1_000_000), 4, RoundingMode.HALF_UP);
    }

    public long eurToMicroUsd(BigDecimal eur) {
        return eur.multiply(BigDecimal.valueOf(1_000_000)).divide(eurPerUsd, 0, RoundingMode.HALF_UP).longValue();
    }
}
