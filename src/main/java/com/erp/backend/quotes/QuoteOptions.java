package com.erp.backend.quotes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Quote;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.services.FinnishMoney;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Lisävalinnat (Jobber's optional line items): extras on a quote the customer may tick on the quote
 * page, each with its own price (VAT 0 %). The total the customer sees follows the ticks; the choice
 * is kept when the customer accepts, and the chosen ones go into the job's budget.
 */
@RestController
@RequestMapping("/api/quotes/{quoteId}/options")
@PreAuthorize("hasRole('OFFICE')")
public class QuoteOptions {

    @Entity(name = "QuoteOption")
    @Table(name = "quote_options")
    @Getter
    @Setter
    public static class Row {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "quote_id", nullable = false)
        private Long quoteId;
        @Column(nullable = false, length = 160)
        private String title;
        @Column(length = 1000)
        private String description;
        @Column(nullable = false, precision = 12, scale = 2)
        private BigDecimal amount;
        @Column(nullable = false)
        private boolean selected;
        @Column(nullable = false)
        private int position;
    }

    public record Input(String title, String description, BigDecimal amount, Integer position) {
    }

    /** An option with its price with VAT, and whether the customer chose it. */
    public record View(Long id, String title, String description, BigDecimal amount, BigDecimal amountWithVat, boolean selected) {
        public static View of(Row r) {
            return new View(r.getId(), r.getTitle(), r.getDescription(), r.getAmount(), withVat(r.getAmount()), r.isSelected());
        }
    }

    private final QuoteOptionRepository options;
    private final QuoteRepository quotes;
    private final QuoteOptionService service;

    public QuoteOptions(QuoteOptionRepository options, QuoteRepository quotes, QuoteOptionService service) {
        this.options = options;
        this.quotes = quotes;
        this.service = service;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<View> list(@CompanyId Long tenantId, @PathVariable Long quoteId) {
        quote(tenantId, quoteId);
        return of(quoteId);
    }

    @PostMapping
    @Transactional
    public View add(@CompanyId Long tenantId, @PathVariable Long quoteId, @RequestBody Input input) {
        Quote quote = open(tenantId, quoteId);
        if (options.findByQuoteIdOrderByPositionAscIdAsc(quoteId).size() >= 20) throw bad("Lisävalintoja voi olla enintään 20.");
        Row row = new Row();
        row.setTenantId(tenantId);
        row.setQuoteId(quote.getId());
        apply(row, input);
        row.setPosition(input.position() == null ? options.findByQuoteIdOrderByPositionAscIdAsc(quoteId).size() : input.position());
        return View.of(options.save(row));
    }

    @PutMapping("/{optionId}")
    @Transactional
    public View update(@CompanyId Long tenantId, @PathVariable Long quoteId, @PathVariable Long optionId, @RequestBody Input input) {
        open(tenantId, quoteId);
        Row row = row(quoteId, optionId);
        apply(row, input);
        if (input.position() != null) row.setPosition(input.position());
        return View.of(options.save(row));
    }

    @DeleteMapping("/{optionId}")
    @Transactional
    public void remove(@CompanyId Long tenantId, @PathVariable Long quoteId, @PathVariable Long optionId) {
        open(tenantId, quoteId);
        options.delete(row(quoteId, optionId));
    }

    /** The quote's options, in order. */
    public List<View> of(Long quoteId) {
        return service.of(quoteId);
    }

    /** A net price with VAT 25.5 %. */
    public static BigDecimal withVat(BigDecimal net) {
        return FinnishMoney.money(net.add(net.multiply(FinnishMoney.VAT_RATE))).setScale(2, RoundingMode.HALF_UP);
    }

    private void apply(Row row, Input input) {
        String title = input.title() == null ? null : input.title().strip();
        if (title == null || title.isEmpty()) throw bad("Anna lisävalinnalle nimi.");
        if (input.amount() == null || input.amount().signum() < 0 || input.amount().compareTo(new BigDecimal("1000000")) > 0) throw bad("Anna lisävalinnan hinta.");
        row.setTitle(title.length() > 160 ? title.substring(0, 160) : title);
        String d = input.description() == null || input.description().isBlank() ? null : input.description().strip();
        row.setDescription(d == null ? null : d.length() > 1000 ? d.substring(0, 1000) : d);
        row.setAmount(input.amount().setScale(2, RoundingMode.HALF_UP));
    }

    private Quote quote(Long tenantId, Long quoteId) {
        return quotes.findByIdAndTenantId(quoteId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tarjousta ei löydy."));
    }

    /** Options change only before the customer has answered. */
    private Quote open(Long tenantId, Long quoteId) {
        Quote quote = quote(tenantId, quoteId);
        if (quote.getStatus() == QuoteStatus.ACCEPTED || quote.getStatus() == QuoteStatus.REJECTED || quote.getRespondedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Asiakas on jo vastannut tarjoukseen.");
        }
        return quote;
    }

    private Row row(Long quoteId, Long optionId) {
        return options.findById(optionId).filter((r) -> r.getQuoteId().equals(quoteId))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lisävalintaa ei löydy."));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
