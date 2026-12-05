package com.erp.backend.controllers;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.config.TenantContext;
import com.erp.backend.entities.Product;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Project;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.ProductRepository;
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
    private final CurrentTenant currentTenant;
    private final ProductRepository productRepository;

    public QuoteController(QuoteCalculationService quoteCalculationService,
                          QuoteRepository quoteRepository,
                          QuoteProjectService quoteProjectService,
                          CurrentTenant currentTenant,
                          ProductRepository productRepository) {
        this.quoteCalculationService = quoteCalculationService;
        this.quoteRepository = quoteRepository;
        this.quoteProjectService = quoteProjectService;
        this.currentTenant = currentTenant;
        this.productRepository = productRepository;
    }

    @GetMapping("/products")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<List<ProductOption>> listProducts(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(productRepository.findByTenantId(tenantId).stream()
            .map(ProductOption::from)
            .collect(Collectors.toList()));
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
    public ResponseEntity<QuoteSummary> calculateQuote(@RequestParam(required = false) Long tenantId,
                                               @RequestParam String clientName,
                                               @RequestParam String projectDescription,
                                               @RequestParam String productCode,
                                               @RequestParam int quantity,
                                               @RequestParam int laborHours,
                                               @RequestParam(defaultValue = "20") BigDecimal targetMarginPercent) {
        Long resolvedTenant = currentTenant.requireId(tenantId == null ? null : String.valueOf(tenantId));
        return ResponseEntity.ok(QuoteSummary.from(quoteCalculationService.createQuote(
            resolvedTenant,
            clientName,
            projectDescription,
            productCode,
            quantity,
            laborHours,
            targetMarginPercent
        )));
    }

    @PostMapping("/quotes/{quoteId}/accept")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<QuoteSummary> acceptQuote(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                    @PathVariable Long quoteId) {
        Quote quote = quoteRepository.findByIdAndTenantId(quoteId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjousta ei löydy"));
        quote.setStatus(QuoteStatus.ACCEPTED);
        return ResponseEntity.ok(QuoteSummary.from(quoteRepository.save(quote)));
    }

    @PutMapping("/quotes/{quoteId}")
    @PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
    public ResponseEntity<QuoteSummary> updateQuote(@RequestHeader("X-Tenant-Id") Long tenantId,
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

    public record ProductOption(String code, String name, BigDecimal unitPrice) {
        static ProductOption from(Product product) {
            return new ProductOption(product.getCode(), product.getName(), product.getUnitPrice());
        }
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
                               LocalDate validityDate, String paymentTerms, Long convertedProjectId) {
        static QuoteSummary from(Quote quote) {
            return new QuoteSummary(quote.getId(), quote.getQuoteNumber(), quote.getTitle(),
                quote.getStatus() == null ? null : quote.getStatus().name(),
                quote.getCustomer() == null ? null : quote.getCustomer().getId(),
                quote.getCustomer() == null ? null : quote.getCustomer().getName(),
                quote.getCustomer() == null || quote.getCustomer().getType() == null ? null : quote.getCustomer().getType().name(),
                quote.getLabourAmount() == null ? BigDecimal.ZERO : quote.getLabourAmount(),
                quote.getMaterialAmount() == null ? BigDecimal.ZERO : quote.getMaterialAmount(),
                quote.getSubtotal(), quote.getVat(), quote.getTotalAmount(),
                quote.getMarginPercent() == null ? BigDecimal.ZERO : quote.getMarginPercent(),
                quote.getValidityDate(), quote.getPaymentTerms(), quote.getConvertedProjectId());
        }
    }
}
