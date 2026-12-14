package com.erp.backend.controllers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Quote;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.AuditService;
import com.erp.backend.services.QuoteCalculationService;

/**
 * The quote pipeline: requests (tarjouspyynnöt), pricing a request, moving a quote between stages
 * (sent, won, lost, archive) with an owner and a follow-up date, and a CSV export for Excel.
 */
@RestController
@RequestMapping("/api/quotes")
@PreAuthorize("hasRole('OFFICE')")
public class QuotePipelineController {

    /** Field-injected so the constructor stays as it was; see publicapi.WebhookEvents. */
    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.publicapi.WebhookEvents webhookEvents;


    private static final Set<QuoteStatus> STAGES = Set.of(QuoteStatus.DRAFT, QuoteStatus.SENT, QuoteStatus.ACCEPTED, QuoteStatus.REJECTED, QuoteStatus.ARCHIVED);

    private final QuoteRepository quotes;
    private final UserRepository users;
    private final QuoteCalculationService calculation;
    private final AuditService audit;

    public QuotePipelineController(QuoteRepository quotes, UserRepository users, QuoteCalculationService calculation, AuditService audit) {
        this.quotes = quotes;
        this.users = users;
        this.calculation = calculation;
        this.audit = audit;
    }

    public record NewRequest(Long customerId, String clientName, String title, String description, String source, Long ownerId,
                             LocalDate followUpDate) {
    }

    public record PipelineChange(String status, Long ownerId, LocalDate followUpDate, String lostReason, String source,
                                 Boolean clearFollowUp) {
    }

    @PostMapping("/requests")
    @Transactional
    public ResponseEntity<QuoteController.QuoteSummary> createRequest(@CompanyId Long tenantId, @RequestBody NewRequest request) {
        Quote quote = calculation.createRequest(tenantId,
            new QuoteCalculationService.QuoteRequest(request.customerId(), request.clientName(), request.title(), null, null, null, null),
            request.description());
        quote.setSource(clean(request.source(), 60));
        quote.setFollowUpDate(request.followUpDate());
        if (request.ownerId() != null) quote.setOwner(owner(tenantId, request.ownerId()));
        audit.record("quote.request", "Quote", quote.getId(), quote.getTitle());
        return ResponseEntity.status(HttpStatus.CREATED).body(QuoteController.QuoteSummary.from(quote));
    }

    @PostMapping("/{quoteId}/price")
    public QuoteController.QuoteSummary price(@CompanyId Long tenantId, @PathVariable Long quoteId,
                                              @RequestBody QuoteCalculationService.QuoteRequest request) {
        return QuoteController.QuoteSummary.from(calculation.priceRequest(tenantId, quoteId, request));
    }

    @PutMapping("/{quoteId}/pipeline")
    @Transactional
    public QuoteController.QuoteSummary change(@CompanyId Long tenantId, @PathVariable Long quoteId, @RequestBody PipelineChange change) {
        Quote quote = quotes.findByIdAndTenantId(quoteId, tenantId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tarjousta ei löydy"));
        if (change.status() != null && !change.status().isBlank()) {
            QuoteStatus status;
            try {
                status = QuoteStatus.valueOf(change.status());
            } catch (IllegalArgumentException e) {
                throw bad("Tuntematon vaihe");
            }
            if (!STAGES.contains(status)) throw bad("Tarjouspyynnön voi siirtää eteenpäin vasta, kun se on hinnoiteltu");
            if (quote.getStatus() == QuoteStatus.REQUEST && status != QuoteStatus.REJECTED && status != QuoteStatus.ARCHIVED) {
                throw bad("Hinnoittele tarjouspyyntö ensin");
            }
            if (status == QuoteStatus.REJECTED) {
                String reason = clean(change.lostReason(), 300);
                if (reason == null) throw bad("Kirjoita, miksi tarjous hävittiin");
                quote.setLostReason(reason);
            }
            if (status == QuoteStatus.ACCEPTED || status == QuoteStatus.REJECTED) quote.setDecidedAt(LocalDateTime.now(ZoneId.systemDefault()));
            else if (status != QuoteStatus.ARCHIVED) quote.setDecidedAt(null);
            if (status != QuoteStatus.REJECTED && status != QuoteStatus.ARCHIVED) quote.setLostReason(null);
            audit.record("quote.stage", "Quote", quoteId, quote.getQuoteNumber() + ": " + quote.getStatus() + " → " + status);
            if (status == QuoteStatus.ACCEPTED && quote.getStatus() != QuoteStatus.ACCEPTED) webhookEvents.quoteAccepted(quote);
            quote.setStatus(status);
        }
        if (change.ownerId() != null) quote.setOwner(change.ownerId() == 0 ? null : owner(tenantId, change.ownerId()));
        if (Boolean.TRUE.equals(change.clearFollowUp())) quote.setFollowUpDate(null);
        else if (change.followUpDate() != null) quote.setFollowUpDate(change.followUpDate());
        if (change.source() != null) quote.setSource(clean(change.source(), 60));
        quote.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        return QuoteController.QuoteSummary.from(quote);
    }

    /** Excel-friendly CSV: semicolons, decimal commas, UTF-8 with a byte order mark. */
    @GetMapping("/export.csv")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> export(@CompanyId Long tenantId, @RequestParam(required = false) String status) {
        DateTimeFormatter date = DateTimeFormatter.ofPattern("d.M.yyyy");
        StringBuilder csv = new StringBuilder("﻿Numero;Otsikko;Asiakas;Vaihe;Vastuuhenkilö;Lähde;Arvo alv 0;Yhteensä;Luotu;Seuraava yhteydenotto;Häviön syy\r\n");
        List<Quote> rows = quotes.findByTenantId(tenantId).stream()
            .filter((quote) -> status == null || status.isBlank() || quote.getStatus().name().equals(status))
            .sorted(Comparator.comparing(Quote::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
        for (Quote quote : rows) {
            csv.append(String.join(";",
                cell(quote.getQuoteNumber()), cell(quote.getTitle()), cell(quote.getCustomer() == null ? "" : quote.getCustomer().getName()),
                cell(STAGE_NAMES.getOrDefault(quote.getStatus(), quote.getStatus().name())),
                cell(quote.getOwner() == null ? "" : quote.getOwner().getFirstName() + " " + quote.getOwner().getLastName()),
                cell(quote.getSource()), number(quote.getSubtotal()), number(quote.getTotalAmount()),
                quote.getCreatedAt() == null ? "" : quote.getCreatedAt().toLocalDate().format(date),
                quote.getFollowUpDate() == null ? "" : quote.getFollowUpDate().format(date), cell(quote.getLostReason()))).append("\r\n");
        }
        return ResponseEntity.ok()
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("tarjoukset.csv").build().toString())
            .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static final Map<QuoteStatus, String> STAGE_NAMES = Map.of(QuoteStatus.REQUEST, "Tarjouspyyntö", QuoteStatus.DRAFT, "Luonnos",
        QuoteStatus.SENT, "Tarjottu", QuoteStatus.ACCEPTED, "Voitettu", QuoteStatus.REJECTED, "Hävitty", QuoteStatus.ARCHIVED, "Arkisto");

    /** A CSV cell; a leading =, +, - or @ is escaped so a spreadsheet never runs it as a formula. */
    static String cell(String value) {
        if (value == null) return "";
        String text = value.replace("\r", " ").replace("\n", " ");
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return text.contains(";") || text.contains("\"") ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }

    private static String number(BigDecimal value) {
        return value == null ? "" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    private com.erp.backend.entities.User owner(Long tenantId, Long ownerId) {
        return users.findByIdAndTenantId(ownerId, tenantId).orElseThrow(() -> bad("Vastuuhenkilöä ei löydy"));
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (trimmed.length() > max) throw bad("Teksti on liian pitkä (enintään " + max + " merkkiä)");
        return trimmed;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
