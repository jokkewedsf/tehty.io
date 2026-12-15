package com.erp.backend.construction;

import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.entities.User;

/** Job page > Rakentamisilmoitus: the site's details and the monthly report (office only). */
@RestController
public class ConstructionController {

    private final ConstructionReporting reporting;

    public ConstructionController(ConstructionReporting reporting) {
        this.reporting = reporting;
    }

    @GetMapping("/api/projects/{id}/construction-site")
    public ConstructionReporting.Site site(@AuthenticationPrincipal User user, @PathVariable long id) {
        return reporting.site(user, id);
    }

    @PutMapping("/api/projects/{id}/construction-site")
    public ConstructionReporting.Site save(@AuthenticationPrincipal User user, @PathVariable long id, @RequestBody ConstructionReporting.Site site) {
        return reporting.save(user, id, site);
    }

    @GetMapping("/api/projects/{id}/construction-report")
    public ConstructionReporting.Report report(@AuthenticationPrincipal User user, @PathVariable long id, @RequestParam String month) {
        return reporting.report(user, id, month(month));
    }

    @GetMapping("/api/projects/{id}/construction-report.csv")
    public ResponseEntity<byte[]> csv(@AuthenticationPrincipal User user, @PathVariable long id, @RequestParam String month) {
        ConstructionReporting.Report report = reporting.report(user, id, month(month));
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("rakentamisilmoitus-" + report.month() + ".csv").build().toString())
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(reporting.csv(report).getBytes(StandardCharsets.UTF_8));
    }

    private static YearMonth month(String value) {
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Kuukausi muodossa VVVV-KK.");
        }
    }
}
