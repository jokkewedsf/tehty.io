package com.erp.backend.imports;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.erp.backend.config.CurrentTenant;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The import wizard's API under /api/imports. The browser keeps the file and sends it with each
 * step (analyse, preview, commit), so nothing half-imported is stored on the server between steps.
 */
@RestController
public class ImportController {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final ImportService imports;
    private final CurrentTenant currentTenant;

    public ImportController(ImportService imports, CurrentTenant currentTenant) {
        this.imports = imports;
        this.currentTenant = currentTenant;
    }

    @PostMapping(value = "/api/imports/{kind}/analyse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportService.Analysis analyse(@PathVariable String kind, @RequestPart("file") MultipartFile file) {
        return imports.analyse(currentTenant.requireUser(), kind(kind), read(file));
    }

    @PostMapping(value = "/api/imports/{kind}/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportService.Preview preview(@PathVariable String kind, @RequestPart("file") MultipartFile file, @RequestParam String mapping) {
        return imports.preview(currentTenant.requireUser(), kind(kind), read(file), mapping(mapping));
    }

    @PostMapping(value = "/api/imports/{kind}/commit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportService.BatchView commit(@PathVariable String kind, @RequestPart("file") MultipartFile file, @RequestParam String mapping,
                                          @RequestParam(required = false) String saveAs) {
        return imports.commit(currentTenant.requireUser(), kind(kind), read(file), mapping(mapping), saveAs);
    }

    @GetMapping("/api/imports")
    public List<ImportService.BatchView> history() {
        return imports.history(currentTenant.requireUser());
    }

    @PostMapping("/api/imports/{batchId}/rollback")
    public ImportService.BatchView rollback(@PathVariable long batchId) {
        return imports.rollback(currentTenant.requireUser(), batchId);
    }

    @DeleteMapping("/api/imports/mappings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMapping(@PathVariable long id) {
        imports.deleteMapping(currentTenant.requireUser(), id);
    }

    @GetMapping("/api/imports/templates/{kind}")
    public ResponseEntity<byte[]> template(@PathVariable String kind) {
        currentTenant.requireUser();
        ImportKind k = kind(kind);
        String name = k == ImportKind.CUSTOMERS ? "asiakkaat-pohja.csv" : "hinnasto-pohja.csv";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
            .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
            .body(ImportService.template(k));
    }

    private static ImportKind kind(String kind) {
        try {
            return ImportKind.parse(kind);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }

    private static ImportFile read(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valitse tiedosto.");
        if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedosto on liian suuri (enintään 10 Mt).");
        try {
            return ImportFile.read(file.getOriginalFilename(), file.getBytes());
        } catch (ImportFormats.Invalid e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiedostoa ei voitu lukea.");
        }
    }

    private static Map<String, Integer> mapping(String json) {
        try {
            return JSON.readValue(json, new TypeReference<Map<String, Integer>>() { });
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sarakkeiden valinta ei kelpaa.");
        }
    }
}
