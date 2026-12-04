package com.erp.backend.controllers;

import com.erp.backend.config.TenantContext;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Project;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.services.QuoteCalculationService;
import com.erp.backend.services.QuoteProjectService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class QuoteController {

    private final QuoteCalculationService quoteCalculationService;
    private final QuoteRepository quoteRepository;
    private final QuoteProjectService quoteProjectService;

    public QuoteController(QuoteCalculationService quoteCalculationService,
                          QuoteRepository quoteRepository,
                          QuoteProjectService quoteProjectService) {
        this.quoteCalculationService = quoteCalculationService;
        this.quoteRepository = quoteRepository;
        this.quoteProjectService = quoteProjectService;
    }

    @GetMapping("/quotes")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<List<QuoteSummary>> listQuotes(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(quoteRepository.findByTenantId(tenantId).stream()
            .map(QuoteSummary::from)
            .collect(Collectors.toList()));
    }

    @PostMapping("/quotes/calculate")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<Quote> calculateQuote(@RequestParam Long tenantId,
                                               @RequestParam String clientName,
                                               @RequestParam String projectDescription,
                                               @RequestParam String productCode,
                                               @RequestParam int quantity,
                                               @RequestParam int laborHours,
                                               @RequestParam(defaultValue = "20") BigDecimal targetMarginPercent) {
        return ResponseEntity.ok(quoteCalculationService.createQuote(
            tenantId,
            clientName,
            projectDescription,
            productCode,
            quantity,
            laborHours,
            targetMarginPercent
        ));
    }

    @GetMapping("/quotes/{quoteId}/pdf")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<byte[]> exportQuotePdf(@PathVariable Long quoteId) {
        String tenantId = TenantContext.getCurrentTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }

        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, Long.valueOf(tenantId))
            .orElseThrow(() -> new IllegalArgumentException("Quote not found for tenant: " + tenantId));

        String pdfBody = "Quote: " + quote.getTitle() + "\n"
            + "Status: " + quote.getStatus() + "\n"
            + "Total: " + quote.getTotalAmount() + "\n"
            + "Target margin: " + quote.getTargetMargin();

        byte[] pdfBytes = pdfBody.getBytes(StandardCharsets.UTF_8);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("attachment", "quote-" + quoteId + ".pdf");

        return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
    }

    @PostMapping("/quotes/{quoteId}/convert-to-project")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<ProjectSummary> convertToProject(@RequestHeader("X-Tenant-Id") Long tenantId,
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
                               BigDecimal totalAmount, LocalDate validityDate) {
        static QuoteSummary from(Quote quote) {
            return new QuoteSummary(quote.getId(), quote.getQuoteNumber(), quote.getTitle(),
                quote.getStatus() == null ? null : quote.getStatus().name(),
                quote.getTotalAmount(), quote.getValidityDate());
        }
    }
}
