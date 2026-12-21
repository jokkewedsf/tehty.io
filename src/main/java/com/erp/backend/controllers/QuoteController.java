package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Project;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.services.PortalService;
import com.erp.backend.services.QuoteCalculationService;
import com.erp.backend.services.QuoteProjectService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class QuoteController {

    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private final QuoteCalculationService quoteCalculationService;
    private final QuoteRepository quoteRepository;
    private final QuoteProjectService quoteProjectService;
    private final PortalService portalService;

    public QuoteController(QuoteCalculationService quoteCalculationService,
                          QuoteRepository quoteRepository,
                          QuoteProjectService quoteProjectService,
                          PortalService portalService) {
        this.quoteCalculationService = quoteCalculationService;
        this.quoteRepository = quoteRepository;
        this.quoteProjectService = quoteProjectService;
        this.portalService = portalService;
    }

    @GetMapping("/quotes")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<List<QuoteSummary>> listQuotes(@CompanyId Long tenantId) {
        return ResponseEntity.ok(quoteRepository.findByTenantId(tenantId).stream()
            .map(QuoteSummary::from)
            .collect(Collectors.toList()));
    }

    @PostMapping("/quotes/calculate")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<QuoteSummary> calculateQuote(@CompanyId Long tenantId,
                                                       @RequestBody QuoteCalculationService.QuoteRequest request) {
        return ResponseEntity.ok(QuoteSummary.from(quoteCalculationService.createQuote(tenantId, request)));
    }

    @PostMapping("/quotes/{quoteId}/accept")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<QuoteSummary> acceptQuote(@CompanyId Long tenantId,
                                                    @PathVariable Long quoteId) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjousta ei löydy"));
        if (quote.getStatus() != QuoteStatus.ACCEPTED) webhookEvents.quoteAccepted(quote);
        quote.setStatus(QuoteStatus.ACCEPTED);
        return ResponseEntity.ok(QuoteSummary.from(quoteRepository.save(quote)));
    }

    @PutMapping("/quotes/{quoteId}")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<QuoteSummary> updateQuote(@CompanyId Long tenantId,
                                                    @PathVariable Long quoteId,
                                                    @RequestBody UpdateQuoteRequest request) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjousta ei löydy"));
        if (request.title() != null && !request.title().isBlank()) quote.setTitle(request.title().trim());
        if (request.status() != null && !request.status().isBlank()) quote.setStatus(QuoteStatus.valueOf(request.status().trim().toUpperCase()));
        if (request.validityDate() != null) quote.setValidityDate(request.validityDate());
        if (request.paymentTerms() != null && !request.paymentTerms().isBlank()) quote.setPaymentTerms(request.paymentTerms().trim());
        return ResponseEntity.ok(QuoteSummary.from(quoteRepository.save(quote)));
    }

    @PostMapping("/quotes/{quoteId}/share")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<QuoteSummary> shareQuote(@CompanyId Long tenantId, @PathVariable Long quoteId) {
        return ResponseEntity.ok(QuoteSummary.from(portalService.share(tenantId, quoteId)));
    }

    @PostMapping("/quotes/{quoteId}/convert-to-project")
    @PreAuthorize("hasRole('OFFICE')")
    public ResponseEntity<ProjectSummary> convertToProject(@CompanyId Long tenantId,
                                                           @PathVariable Long quoteId,
                                                           @RequestBody(required = false) ConvertQuoteRequest request) {
        Project project = quoteProjectService.convertAcceptedQuote(
            tenantId,
            quoteId,
            request == null ? null : request.name()
        );
        return ResponseEntity.ok(ProjectSummary.from(project));
    }

    public record ConvertQuoteRequest(String name) { }

    public record UpdateQuoteRequest(String title, String status, LocalDate validityDate, String paymentTerms) { }

    public record ProjectSummary(Long id, String name, String clientName, String status,
                                 LocalDate startDate, LocalDate endDate,
                                 BigDecimal budget, BigDecimal progressPercent) {
        static ProjectSummary from(Project project) {
            return new ProjectSummary(project.getId(), project.getName(), project.getClientName(),
                project.getStatus().name(), project.getStartDate(), project.getEndDate(),
                project.getBudget(), project.getProgressPercent());
        }
    }

    public record QuoteSummary(Long id, String quoteNumber, String title, String status,
                               Long customerId, String customerName, String customerType,
                               BigDecimal labourAmount, BigDecimal materialAmount, BigDecimal subtotal,
                               BigDecimal vat, BigDecimal totalAmount, BigDecimal marginPercent,
                               LocalDate validityDate, String paymentTerms, Long convertedProjectId,
                               String shareToken, String responseName, String responseComment, LocalDateTime respondedAt,
                               Long ownerId, String ownerName, LocalDate followUpDate, String source, String requestDescription,
                               String lostReason, LocalDateTime decidedAt, LocalDateTime createdAt,
                               LocalDateTime sentAt, int followUpsSent, LocalDateTime lastFollowUpAt) {
        public static QuoteSummary from(Quote quote) {
            return new QuoteSummary(quote.getId(), quote.getQuoteNumber(), quote.getTitle(),
                quote.getStatus() == null ? null : quote.getStatus().name(),
                quote.getCustomer() == null ? null : quote.getCustomer().getId(),
                quote.getCustomer() == null ? null : quote.getCustomer().getName(),
                quote.getCustomer() == null || quote.getCustomer().getType() == null ? null : quote.getCustomer().getType().name(),
                quote.getLabourAmount() == null ? BigDecimal.ZERO : quote.getLabourAmount(),
                quote.getMaterialAmount() == null ? BigDecimal.ZERO : quote.getMaterialAmount(),
                quote.getSubtotal(), quote.getVat(), quote.getTotalAmount(),
                quote.getMarginPercent() == null ? BigDecimal.ZERO : quote.getMarginPercent(),
                quote.getValidityDate(), quote.getPaymentTerms(), quote.getConvertedProjectId(),
                quote.getShareToken(), quote.getResponseName(), quote.getResponseComment(), quote.getRespondedAt(),
                quote.getOwner() == null ? null : quote.getOwner().getId(),
                quote.getOwner() == null ? null : (quote.getOwner().getFirstName() + " " + quote.getOwner().getLastName()).trim(),
                quote.getFollowUpDate(), quote.getSource(), quote.getRequestDescription(), quote.getLostReason(), quote.getDecidedAt(),
                quote.getCreatedAt(), quote.getSentAt(), quote.getFollowUpsSent(), quote.getLastFollowUpAt());
        }
    }
}
