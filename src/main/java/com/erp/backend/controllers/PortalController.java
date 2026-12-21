package com.erp.backend.controllers;

import com.erp.backend.entities.Quote;
import com.erp.backend.services.PortalService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/portal")
public class PortalController {

    private final PortalService portalService;

    private final com.erp.backend.services.ContractBillingService billingService;

    public PortalController(PortalService portalService, com.erp.backend.services.ContractBillingService billingService) {
        this.portalService = portalService;
        this.billingService = billingService;
    }

    /** The customer's approval page for extra work. */
    @GetMapping("/extra-work/{token}")
    public ExtraWorkView extraWork(@PathVariable String token) {
        return ExtraWorkView.from(billingService.byToken(token));
    }

    @PostMapping("/extra-work/{token}/respond")
    public ExtraWorkView respondExtraWork(@PathVariable String token, @RequestBody RespondRequest request) {
        return ExtraWorkView.from(billingService.respond(token, "ACCEPTED".equals(request.decision()) || "APPROVED".equals(request.decision()),
            request.name()));
    }

    public record ExtraWorkView(String title, String description, java.math.BigDecimal amount, java.math.BigDecimal vat,
                                java.math.BigDecimal total, String status, String decisionName, String projectName, String siteAddress,
                                CompanyController.CompanyResponse seller) {
        static ExtraWorkView from(com.erp.backend.entities.ExtraWork work) {
            java.math.BigDecimal vat = com.erp.backend.services.FinnishMoney.money(work.getAmount().multiply(com.erp.backend.services.FinnishMoney.VAT_RATE));
            return new ExtraWorkView(work.getTitle(), work.getDescription(), work.getAmount(), vat, work.getAmount().add(vat),
                work.getStatus().name(), work.getDecisionName(), work.getProject().getName(), work.getProject().getSiteAddress(),
                CompanyController.CompanyResponse.from(work.getTenant()));
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.quotes.QuoteOptionService quoteOptions;

    @GetMapping("/{token}")
    public ResponseEntity<PortalPayload> view(@PathVariable String token) {
        Quote quote = portalService.requireByToken(token);
        return ResponseEntity.ok(PortalPayload.from(quote, portalService.invoicesFor(quote), quoteOptions.of(quote.getId())));
    }

    /** Accepting keeps the customer's ticked options (Lisävalinnat). */
    @PostMapping("/{token}/respond")
    public ResponseEntity<PortalPayload> respond(@PathVariable String token, @RequestBody RespondRequest request) {
        Quote quote = portalService.respond(token, request.decision(), request.name(), request.comment());
        if (quote.getStatus() == com.erp.backend.enums.QuoteStatus.ACCEPTED) quoteOptions.choose(quote.getId(), request.options());
        return ResponseEntity.ok(PortalPayload.from(quote, portalService.invoicesFor(quote), quoteOptions.of(quote.getId())));
    }

    public record RespondRequest(String decision, String name, String comment, List<Long> options) {
        /** Without options (older pages, extra work). */
        public RespondRequest(String decision, String name, String comment) {
            this(decision, name, comment, null);
        }
    }

    public record PortalPayload(QuoteController.QuoteSummary quote, String customerAddress, String customerCity,
                                List<InvoiceController.InvoiceSummary> invoices, CompanyController.CompanyResponse seller,
                                List<com.erp.backend.quotes.QuoteOptions.View> options) {
        static PortalPayload from(Quote quote, List<com.erp.backend.entities.Invoice> invoices, List<com.erp.backend.quotes.QuoteOptions.View> options) {
            String address = quote.getCustomer() == null ? null : quote.getCustomer().getAddress();
            String city = quote.getCustomer() == null ? null : quote.getCustomer().getCity();
            return new PortalPayload(QuoteController.QuoteSummary.from(quote), address, city,
                invoices.stream().map(InvoiceController.InvoiceSummary::from).toList(),
                CompanyController.CompanyResponse.from(quote.getTenant()), options);
        }
    }
}
