package com.erp.backend.services;

import com.erp.backend.entities.Invoice;
import com.erp.backend.entities.Quote;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.InvoiceRepository;
import com.erp.backend.repositories.QuoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class PortalService {

    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private final QuoteRepository quoteRepository;
    private final InvoiceRepository invoiceRepository;

    public PortalService(QuoteRepository quoteRepository, InvoiceRepository invoiceRepository) {
        this.quoteRepository = quoteRepository;
        this.invoiceRepository = invoiceRepository;
    }

    @Transactional
    public Quote share(Long tenantId, Long quoteId) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjousta ei löydy"));
        if (quote.getStatus() == QuoteStatus.REQUEST) throw new IllegalArgumentException("Hinnoittele tarjouspyyntö ennen kuin lähetät sen asiakkaalle");
        if (quote.getShareToken() == null || quote.getShareToken().isBlank()) {
            quote.setShareToken(UUID.randomUUID().toString().replace("-", ""));
        }
        if (quote.getStatus() == QuoteStatus.DRAFT) {
            quote.setStatus(QuoteStatus.SENT);
        }
        // Follow-ups count from when the quote first went to the customer.
        if (quote.getSentAt() == null) quote.setSentAt(LocalDateTime.now());
        return quoteRepository.save(quote);
    }

    @Transactional(readOnly = true)
    public Quote requireByToken(String token) {
        // Links of a suspended or deleted company stop working.
        return quoteRepository.findByShareToken(token)
            .filter(quote -> quote.getTenant().isActive())
            .orElseThrow(() -> new IllegalArgumentException("Asiakaslinkki ei ole voimassa"));
    }

    @Transactional(readOnly = true)
    public List<Invoice> invoicesFor(Quote quote) {
        if (quote.getCustomer() == null) return List.of();
        return invoiceRepository.findByTenantId(quote.getTenant().getId()).stream()
            .filter(invoice -> invoice.getCustomer() != null && invoice.getCustomer().getId().equals(quote.getCustomer().getId()))
            .toList();
    }

    @Transactional
    public Quote respond(String token, String decision, String name, String comment) {
        Quote quote = requireByToken(token);
        if (quote.getRespondedAt() != null || quote.getStatus() == QuoteStatus.ACCEPTED || quote.getStatus() == QuoteStatus.REJECTED) {
            throw new IllegalStateException("Tarjoukseen on jo vastattu");
        }
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Nimi puuttuu");
        QuoteStatus status = "REJECTED".equalsIgnoreCase(decision) ? QuoteStatus.REJECTED : QuoteStatus.ACCEPTED;
        if (!"ACCEPTED".equalsIgnoreCase(decision) && !"REJECTED".equalsIgnoreCase(decision)) {
            throw new IllegalArgumentException("Valitse hyväksyntä tai hylkäys");
        }
        quote.setStatus(status);
        quote.setResponseName(name.trim());
        quote.setResponseComment(comment == null || comment.isBlank() ? null : comment.trim());
        quote.setRespondedAt(LocalDateTime.now());
        if (status == QuoteStatus.ACCEPTED) webhookEvents.quoteAccepted(quote);
        return quoteRepository.save(quote);
    }
}
