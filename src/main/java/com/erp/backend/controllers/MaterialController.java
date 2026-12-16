package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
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
@PreAuthorize("hasRole('TECHNICIAN')")
public class MaterialController {

    private final MaterialService materialService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.services.MaterialApprovals approvals;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.settings.CompanySettingsService companySettings;

    public record MergeRequest(Long intoId) {
    }

    @PostMapping("/{materialId}/approve")
    public ResponseEntity<MaterialSummary> approve(@org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                   @PathVariable Long materialId) {
        return ResponseEntity.ok(MaterialSummary.from(approvals.approve(user, materialId)));
    }

    @PostMapping("/{materialId}/merge")
    public ResponseEntity<MaterialSummary> merge(@org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                 @PathVariable Long materialId, @RequestBody MergeRequest request) {
        if (request.intoId() == null) throw new IllegalArgumentException("Valitse materiaali, johon yhdistetään");
        return ResponseEntity.ok(MaterialSummary.from(approvals.merge(user, materialId, request.intoId())));
    }

    public MaterialController(MaterialService materialService) {
        this.materialService = materialService;
    }

    @GetMapping
    public ResponseEntity<List<MaterialSummary>> listMaterials(@CompanyId Long tenantId) {
        return ResponseEntity.ok(materialService.findByTenant(tenantId).stream()
            .map(MaterialSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/{sku}")
    public ResponseEntity<Material> getMaterial(@CompanyId Long tenantId,
                                              @PathVariable String sku) {
        return materialService.findBySku(tenantId, sku)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{materialId}")
    public ResponseEntity<MaterialSummary> updateMaterial(@CompanyId Long tenantId,
                                                          @org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                          @PathVariable Long materialId,
                                                          @RequestBody CreateMaterialRequest request) {
        materialService.findByTenant(tenantId).stream().filter((m) -> m.getId().equals(materialId)).findFirst()
            .ifPresent((m) -> approvals.checkEdit(user, m));
        Material material = materialService.updateMaterial(tenantId, materialId, request.name(), request.sku(),
            request.category(), request.salesPrice(), request.stockQuantity(), request.reorderPoint());
        return ResponseEntity.ok(MaterialSummary.from(material));
    }

    @PostMapping
    public ResponseEntity<MaterialSummary> createMaterial(@CompanyId Long tenantId,
                                                 @org.springframework.security.core.annotation.AuthenticationPrincipal com.erp.backend.entities.User user,
                                                 @RequestBody CreateMaterialRequest request) {
        if (user != null && user.getRole() == com.erp.backend.enums.Role.TECHNICIAN && !companySettings.get(tenantId).permissions().techAddMaterials()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Uudet materiaalit lisää toimisto.");
        }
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
        material = approvals.markNew(user, material);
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
                                  BigDecimal stockQuantity, BigDecimal reorderPoint, boolean approved, String createdByName) {
        static MaterialSummary from(Material material) {
            return new MaterialSummary(material.getId(), material.getName(), material.getSku(),
                material.getCategory(), material.getSupplier(), material.getPurchasePrice(), material.getSalesPrice(),
                material.getVat(), material.getStockQuantity(), material.getReorderPoint(), material.isApproved(), material.getCreatedByName());
        }
    }
}
