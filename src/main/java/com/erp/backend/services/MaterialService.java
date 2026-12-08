package com.erp.backend.services;

import com.erp.backend.entities.Material;
import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class MaterialService {

    private final MaterialRepository materialRepository;
    private final TenantRepository tenantRepository;

    public MaterialService(MaterialRepository materialRepository, TenantRepository tenantRepository) {
        this.materialRepository = materialRepository;
        this.tenantRepository = tenantRepository;
    }

    @Transactional(readOnly = true)
    public List<Material> findByTenant(Long tenantId) {
        return materialRepository.findByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public Optional<Material> findBySku(Long tenantId, String sku) {
        return materialRepository.findBySkuAndTenant(sku, tenantId);
    }

    @Transactional
    public Material createMaterial(Long tenantId,
                                  String name,
                                  String sku,
                                  String category,
                                  BigDecimal purchasePrice,
                                  BigDecimal salesPrice,
                                  BigDecimal vat,
                                  BigDecimal stockQuantity,
                                  BigDecimal reorderPoint) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));
        if (sku != null && materialRepository.findBySkuAndTenant(sku.trim(), tenantId).isPresent()) {
            throw new IllegalStateException("Tuotekoodi " + sku.trim() + " on jo käytössä");
        }

        Material material = new Material();
        material.setTenant(tenant);
        material.setName(name == null || name.isBlank() ? "Nimeämätön materiaali" : name.trim());
        material.setSku(sku == null || sku.isBlank() ? "MAT-" + System.currentTimeMillis() : sku.trim());
        material.setCategory(category);
        material.setSupplier("Toimittaja");
        material.setPurchasePrice(purchasePrice == null ? BigDecimal.ZERO : purchasePrice);
        material.setSalesPrice(salesPrice == null ? BigDecimal.ZERO : salesPrice);
        material.setVat(vat == null ? new BigDecimal("25.50") : vat);
        material.setStockQuantity(stockQuantity == null ? BigDecimal.ZERO : stockQuantity);
        material.setReorderPoint(reorderPoint == null ? BigDecimal.ZERO : reorderPoint);
        material.setNotes("Luotu palvelussa");
        material.setCreatedAt(LocalDateTime.now());
        material.setUpdatedAt(LocalDateTime.now());

        return materialRepository.save(material);
    }

    @Transactional
    public Material updateMaterial(Long tenantId, Long materialId, String name, String sku, String category,
                                   BigDecimal salesPrice, BigDecimal stockQuantity, BigDecimal reorderPoint) {
        Material material = materialRepository.findByIdAndTenantId(materialId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Materiaalia ei löydy"));
        if (name != null && !name.isBlank()) material.setName(name.trim());
        if (sku != null && !sku.isBlank()) material.setSku(sku.trim());
        if (category != null) material.setCategory(category);
        if (salesPrice != null) material.setSalesPrice(salesPrice);
        if (stockQuantity != null) material.setStockQuantity(stockQuantity);
        if (reorderPoint != null) material.setReorderPoint(reorderPoint);
        material.setVat(new BigDecimal("25.50"));
        material.setUpdatedAt(LocalDateTime.now());
        return materialRepository.save(material);
    }
}
