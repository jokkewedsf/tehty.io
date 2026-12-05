package com.erp.backend.controllers;

import com.erp.backend.entities.Material;
import com.erp.backend.services.MaterialService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/materials")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class MaterialController {

    private final MaterialService materialService;

    public MaterialController(MaterialService materialService) {
        this.materialService = materialService;
    }

    @GetMapping
    public ResponseEntity<List<MaterialSummary>> listMaterials(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(materialService.findByTenant(tenantId).stream()
            .map(MaterialSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/{sku}")
    public ResponseEntity<Material> getMaterial(@RequestHeader("X-Tenant-Id") Long tenantId,
                                              @PathVariable String sku) {
        return materialService.findBySku(tenantId, sku)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{materialId}")
    public ResponseEntity<MaterialSummary> updateMaterial(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                          @PathVariable Long materialId,
                                                          @RequestBody CreateMaterialRequest request) {
        Material material = materialService.updateMaterial(tenantId, materialId, request.name(), request.sku(),
            request.category(), request.salesPrice(), request.stockQuantity(), request.reorderPoint());
        return ResponseEntity.ok(MaterialSummary.from(material));
    }

    @PostMapping
    public ResponseEntity<MaterialSummary> createMaterial(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                 @RequestBody CreateMaterialRequest request) {
        Material material = materialService.createMaterial(
            tenantId,
            request.name(),
            request.sku(),
            request.category(),
            request.purchasePrice(),
            request.salesPrice(),
            request.vat(),
            request.stockQuantity(),
            request.reorderPoint()
        );
        return ResponseEntity.ok(MaterialSummary.from(material));
    }

    public record CreateMaterialRequest(String name,
                                       String sku,
                                       String category,
                                       BigDecimal purchasePrice,
                                       BigDecimal salesPrice,
                                       BigDecimal vat,
                                       BigDecimal stockQuantity,
                                       BigDecimal reorderPoint) {
    }

    public record MaterialSummary(Long id, String name, String sku, String category, String supplier,
                                  BigDecimal purchasePrice, BigDecimal salesPrice, BigDecimal vat,
                                  BigDecimal stockQuantity, BigDecimal reorderPoint) {
        static MaterialSummary from(Material material) {
            return new MaterialSummary(material.getId(), material.getName(), material.getSku(),
                material.getCategory(), material.getSupplier(), material.getPurchasePrice(), material.getSalesPrice(),
                material.getVat(), material.getStockQuantity(), material.getReorderPoint());
        }
    }
}
