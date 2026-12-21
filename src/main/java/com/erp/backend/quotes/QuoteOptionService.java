package com.erp.backend.quotes;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reading and choosing a quote's options, for the public quote page, the job made from the quote and
 * the follow-up e-mails. Apart from the office's API, which only signed-in office people may call.
 */
@Service
public class QuoteOptionService {

    private final QuoteOptionRepository options;

    public QuoteOptionService(QuoteOptionRepository options) {
        this.options = options;
    }

    /** The quote's options, in order. */
    public List<QuoteOptions.View> of(Long quoteId) {
        return options.findByQuoteIdOrderByPositionAscIdAsc(quoteId).stream().map(QuoteOptions.View::of).toList();
    }

    /** Keeps the customer's ticks (ids of this quote's options; others are ignored). */
    @Transactional
    public void choose(Long quoteId, Collection<Long> chosen) {
        for (QuoteOptions.Row row : options.findByQuoteIdOrderByPositionAscIdAsc(quoteId)) {
            row.setSelected(chosen != null && chosen.contains(row.getId()));
            options.save(row);
        }
    }

    /** The chosen options' price with VAT, to add to the quote's total. */
    public BigDecimal chosenWithVat(Long quoteId) {
        return options.findByQuoteIdOrderByPositionAscIdAsc(quoteId).stream().filter(QuoteOptions.Row::isSelected)
            .map((r) -> QuoteOptions.withVat(r.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

}
