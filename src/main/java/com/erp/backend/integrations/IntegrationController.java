package com.erp.backend.integrations;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CurrentTenant;

/** Integrations under /api/integrations: cards, connect, invoice batches out, e-invoices in, the transfer log. */
@RestController
public class IntegrationController {

    private final IntegrationService integrations;
    private final CurrentTenant currentTenant;

    public IntegrationController(IntegrationService integrations, CurrentTenant currentTenant) {
        this.integrations = integrations;
        this.currentTenant = currentTenant;
    }

    @GetMapping("/api/integrations")
    public List<IntegrationService.Card> cards() {
        return integrations.cards(currentTenant.requireUser());
    }

    public record Connect(String mode, Map<String, String> credentials) {
    }

    @PutMapping("/api/integrations/{provider}")
    public IntegrationService.Card connect(@PathVariable String provider, @RequestBody Connect body) {
        return integrations.connect(currentTenant.requireUser(), provider(provider), body.mode(), body.credentials());
    }

    @DeleteMapping("/api/integrations/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@PathVariable String provider) {
        integrations.disconnect(currentTenant.requireUser(), provider(provider));
    }

    @PostMapping("/api/integrations/{provider}/invoices.zip")
    public ResponseEntity<byte[]> export(@PathVariable String provider, @RequestParam(defaultValue = "false") boolean all) {
        IntegrationService.Batch batch = integrations.exportInvoices(currentTenant.requireUser(), provider(provider), all);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + batch.fileName() + "\"")
            .header("X-Invoice-Count", String.valueOf(batch.invoices()))
            .contentType(MediaType.parseMediaType("application/zip"))
            .body(batch.zip());
    }

    @PostMapping(value = "/api/integrations/{provider}/purchase-invoices", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public IntegrationService.Imported importInvoice(@PathVariable String provider, @RequestPart("file") MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse Finvoice-tiedosto.");
        if (file.getSize() > 5L * 1024 * 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedosto on liian suuri (enintään 5 Mt).");
        try {
            return integrations.importPurchaseInvoice(currentTenant.requireUser(), provider(provider), file.getOriginalFilename(), file.getBytes());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedostoa ei voitu lukea.");
        }
    }

    @PostMapping("/api/integrations/{provider}/payroll.csv")
    public ResponseEntity<byte[]> payroll(@PathVariable String provider, @RequestParam java.time.LocalDate from, @RequestParam java.time.LocalDate to) {
        IntegrationService.Payroll payroll = integrations.exportPayroll(currentTenant.requireUser(), provider(provider), from, to);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + payroll.fileName() + "\"")
            .header("X-Rows", String.valueOf(payroll.rows()))
            .header("X-Unapproved", String.valueOf(payroll.unapproved()))
            .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
            .body(payroll.csv());
    }

    @GetMapping("/api/integrations/transfers")
    public List<IntegrationService.TransferView> transfers() {
        return integrations.log(currentTenant.requireUser());
    }

    private static Provider provider(String value) {
        try {
            return Provider.parse(value);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }
}
