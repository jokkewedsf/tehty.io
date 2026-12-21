package com.erp.backend.quotes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.controllers.QuoteController;
import com.erp.backend.email.EmailOutbox;
import com.erp.backend.entities.Quote;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.settings.CompanySettings;
import com.erp.backend.settings.CompanySettingsService;
import com.erp.backend.tenancy.TenantAddresses;
import com.erp.backend.tenancy.TenantScope;

/**
 * Tarjousten muistutukset (Jobber's quote follow-ups): a sent quote without an answer gets an e-mail
 * to the customer after the company's number of days, and a second one later, with the quote link.
 * Every morning; the office can also send one at once from the quote.
 */
@Component
public class QuoteFollowUps {

    private static final DateTimeFormatter FI = DateTimeFormatter.ofPattern("d.M.yyyy");

    private final QuoteRepository quotes;
    private final TenantRepository tenants;
    private final CompanySettingsService settings;
    private final EmailOutbox emails;
    private final TenantAddresses addresses;
    private final QuoteOptionService options;
    private final TransactionTemplate transactions;

    public QuoteFollowUps(QuoteRepository quotes, TenantRepository tenants, CompanySettingsService settings, EmailOutbox emails,
                          TenantAddresses addresses, QuoteOptionService options, TransactionTemplate transactions) {
        this.quotes = quotes;
        this.tenants = tenants;
        this.settings = settings;
        this.emails = emails;
        this.addresses = addresses;
        this.options = options;
        this.transactions = transactions;
    }

    @Scheduled(cron = "${app.quotes.follow-up-cron:0 7 9 * * *}", zone = "Europe/Helsinki")
    public void daily() {
        TenantScope.asSystem(() -> {
            run(LocalDateTime.now());
            return null;
        });
    }

    /** Sends the follow-ups that are due at {@code now}; returns how many went out. */
    public int run(LocalDateTime now) {
        int sent = 0;
        for (var tenant : tenants.findAll()) {
            if (!tenant.isActive()) continue;
            CompanySettings.QuoteFollowUp rules = settings.get(tenant.getId()).quoteFollowUp();
            if (!rules.enabled()) continue;
            for (Quote quote : quotes.findByTenantId(tenant.getId())) {
                if (!due(quote, rules, now)) continue;
                Boolean ok = transactions.execute((status) -> send(quote.getId(), tenant.getId(), rules, now));
                if (Boolean.TRUE.equals(ok)) sent++;
            }
        }
        return sent;
    }

    static boolean due(Quote quote, CompanySettings.QuoteFollowUp rules, LocalDateTime now) {
        if (quote.getStatus() != QuoteStatus.SENT || quote.getRespondedAt() != null || quote.getSentAt() == null) return false;
        if (quote.getValidityDate() != null && quote.getValidityDate().isBefore(now.toLocalDate())) return false;
        int days = quote.getFollowUpsSent() == 0 ? rules.firstDays() : quote.getFollowUpsSent() == 1 ? rules.secondDays() : 0;
        if (days <= 0) return false;
        return !quote.getSentAt().toLocalDate().plusDays(days).isAfter(now.toLocalDate());
    }

    private boolean send(Long quoteId, Long tenantId, CompanySettings.QuoteFollowUp rules, LocalDateTime now) {
        Quote quote = quotes.findByIdAndTenantId(quoteId, tenantId).orElse(null);
        if (quote == null) return false;
        String to = recipient(quote);
        if (to == null) return false;
        mail(quote, to, rules.text(), quote.getFollowUpsSent() + 1);
        quote.setFollowUpsSent(quote.getFollowUpsSent() + 1);
        quote.setLastFollowUpAt(now);
        quotes.save(quote);
        return true;
    }

    private void mail(Quote quote, String to, String text, int number) {
        String link = addresses.linkBase(quote.getTenant()) + "/portaali/?t=" + quote.getShareToken();
        BigDecimal extras = options.of(quote.getId()).size() > 0 ? BigDecimal.ONE : BigDecimal.ZERO;
        StringBuilder body = new StringBuilder(text).append("\n\n")
            .append("Tarjous ").append(quote.getQuoteNumber()).append(": ").append(quote.getTitle()).append("\n")
            .append("Yhteensä ").append(euro(quote.getTotalAmount())).append(" (sis. alv)");
        if (extras.signum() > 0) body.append(", lisäksi valittavissa lisävalintoja");
        body.append("\n");
        if (quote.getValidityDate() != null) body.append("Voimassa ").append(quote.getValidityDate().format(FI)).append(" asti\n");
        body.append("\n").append(link).append("\n\nYstävällisin terveisin\n").append(quote.getTenant().getName());
        emails.queue(quote.getTenant().getId(), "quote-follow-up-" + quote.getId() + "-" + number + "-" + LocalDate.now(), to,
            "Muistutus: tarjous " + quote.getQuoteNumber() + " – " + quote.getTenant().getName(), body.toString());
    }

    private static String recipient(Quote quote) {
        var c = quote.getCustomer();
        if (c == null) return null;
        if (c.getEmail() != null && !c.getEmail().isBlank()) return c.getEmail();
        return c.getInvoiceEmail() != null && !c.getInvoiceEmail().isBlank() ? c.getInvoiceEmail() : null;
    }

    private static String euro(BigDecimal v) {
        return v == null ? "–" : String.format(java.util.Locale.forLanguageTag("fi-FI"), "%,.2f €", v).replace('\u00a0', ' ');
    }

    /** "Lähetä muistutus nyt" on the quote. */
    @RestController
    @PreAuthorize("hasRole('OFFICE')")
    public static class Api {
        private final QuoteFollowUps followUps;
        private final QuoteRepository quotes;
        private final CompanySettingsService settings;

        public Api(QuoteFollowUps followUps, QuoteRepository quotes, CompanySettingsService settings) {
            this.followUps = followUps;
            this.quotes = quotes;
            this.settings = settings;
        }

        @PostMapping("/api/quotes/{quoteId}/follow-up")
        @org.springframework.transaction.annotation.Transactional
        public QuoteController.QuoteSummary now(@CompanyId Long tenantId, @PathVariable Long quoteId) {
            Quote quote = quotes.findByIdAndTenantId(quoteId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tarjousta ei löydy."));
            if (quote.getStatus() != QuoteStatus.SENT || quote.getShareToken() == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Muistuttaa voi vain lähetetystä tarjouksesta, johon ei ole vastattu.");
            }
            String to = recipient(quote);
            if (to == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Asiakkaalla ei ole sähköpostiosoitetta.");
            followUps.mail(quote, to, settings.get(tenantId).quoteFollowUp().text(), quote.getFollowUpsSent() + 1);
            quote.setFollowUpsSent(quote.getFollowUpsSent() + 1);
            quote.setLastFollowUpAt(LocalDateTime.now());
            return QuoteController.QuoteSummary.from(quotes.save(quote));
        }
    }
}
