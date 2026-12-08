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

    public PortalController(PortalService portalService) {
        this.portalService = portalService;
    }

    @GetMapping("/{token}")
    public ResponseEntity<PortalPayload> view(@PathVariable String token) {
        Quote quote = portalService.requireByToken(token);
        return ResponseEntity.ok(PortalPayload.from(quote, portalService.invoicesFor(quote)));
    }

    @PostMapping("/{token}/respond")
    public ResponseEntity<PortalPayload> respond(@PathVariable String token, @RequestBody RespondRequest request) {
        Quote quote = portalService.respond(token, request.decision(), request.name(), request.comment());
        return ResponseEntity.ok(PortalPayload.from(quote, portalService.invoicesFor(quote)));
    }

    public record RespondRequest(String decision, String name, String comment) {
    }

    public record PortalPayload(QuoteController.QuoteSummary quote, String customerAddress, String customerCity,
                                List<InvoiceController.InvoiceSummary> invoices, CompanyController.CompanyResponse seller) {
        static PortalPayload from(Quote quote, List<com.erp.backend.entities.Invoice> invoices) {
            String address = quote.getCustomer() == null ? null : quote.getCustomer().getAddress();
            String city = quote.getCustomer() == null ? null : quote.getCustomer().getCity();
            return new PortalPayload(QuoteController.QuoteSummary.from(quote), address, city,
                invoices.stream().map(InvoiceController.InvoiceSummary::from).toList(),
                CompanyController.CompanyResponse.from(quote.getTenant()));
        }
    }
}
