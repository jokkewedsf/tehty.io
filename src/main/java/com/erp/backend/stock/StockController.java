package com.erp.backend.stock;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.User;

/** Varasto: everyone reads stock and moves goods (filling the van); the office keeps locations, receives and counts. */
@RestController
@PreAuthorize("hasRole('TECHNICIAN')")
public class StockController {

    public record LocationInput(String name, Boolean active) {
    }

    public record ReceiveInput(Long materialId, Long locationId, BigDecimal quantity, String note) {
    }

    public record MoveInput(Long materialId, Long fromLocationId, Long toLocationId, BigDecimal quantity, String note) {
    }

    public record CountInput(Long locationId, List<Stock.CountLine> lines, String note) {
    }

    private final Stock stock;

    public StockController(Stock stock) {
        this.stock = stock;
    }

    @GetMapping("/api/stock/locations")
    public List<Stock.Location> locations(@CompanyId Long tenantId) {
        return stock.locations(tenantId);
    }

    @PostMapping("/api/stock/locations")
    @PreAuthorize("hasRole('OFFICE')")
    public Stock.Location addLocation(@CompanyId Long tenantId, @RequestBody LocationInput input) {
        return stock.saveLocation(tenantId, null, input == null ? null : input.name(), input == null ? null : input.active());
    }

    @PutMapping("/api/stock/locations/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    public Stock.Location updateLocation(@CompanyId Long tenantId, @PathVariable Long id, @RequestBody LocationInput input) {
        return stock.saveLocation(tenantId, id, input == null ? null : input.name(), input == null ? null : input.active());
    }

    @DeleteMapping("/api/stock/locations/{id}")
    @PreAuthorize("hasRole('OFFICE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLocation(@CompanyId Long tenantId, @PathVariable Long id) {
        stock.deleteLocation(tenantId, id);
    }

    @GetMapping("/api/stock")
    public List<Stock.Item> items(@CompanyId Long tenantId) {
        return stock.items(tenantId);
    }

    @GetMapping("/api/stock/movements")
    public List<Stock.Movement> movements(@CompanyId Long tenantId, @RequestParam(required = false) Long materialId) {
        return stock.movements(tenantId, materialId, 200);
    }

    @PostMapping("/api/stock/receive")
    @PreAuthorize("hasRole('OFFICE')")
    public Stock.Item receive(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @RequestBody ReceiveInput input) {
        return stock.receive(user, tenantId, input.materialId(), input.locationId(), input.quantity(), input.note());
    }

    @PostMapping("/api/stock/move")
    public Stock.Item move(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @RequestBody MoveInput input) {
        return stock.move(user, tenantId, input.materialId(), input.fromLocationId(), input.toLocationId(), input.quantity(), input.note());
    }

    @PostMapping("/api/stock/count")
    @PreAuthorize("hasRole('OFFICE')")
    public List<Stock.Item> count(@AuthenticationPrincipal User user, @CompanyId Long tenantId, @RequestBody CountInput input) {
        return stock.count(user, tenantId, input.locationId(), input.lines(), input.note());
    }
}
