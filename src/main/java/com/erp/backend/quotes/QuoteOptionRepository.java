package com.erp.backend.quotes;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface QuoteOptionRepository extends JpaRepository<QuoteOptions.Row, Long> {
    List<QuoteOptions.Row> findByQuoteIdOrderByPositionAscIdAsc(Long quoteId);
}
