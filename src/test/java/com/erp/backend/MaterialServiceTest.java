package com.erp.backend;

import com.erp.backend.entities.Material;
import com.erp.backend.entities.Tenant;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.MaterialService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class MaterialServiceTest {

    @Autowired
    private MaterialService materialService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private MaterialRepository materialRepository;

    @Test
    void shouldCreateAndListMaterialsByTenant() {
        Tenant tenant = new Tenant();
        tenant.setName("Material Tenant");
        tenant.setSubdomain("material-tenant");
        tenant = tenantRepository.save(tenant);

        Material material = materialService.createMaterial(
            tenant.getId(),
            "Insulation Board",
            "INS-100",
            "Insulation",
            new BigDecimal("42.50"),
            new BigDecimal("68.00"),
            new BigDecimal("24.00"),
            new BigDecimal("120.00"),
            new BigDecimal("30.00")
        );

        assertThat(material.getId()).isNotNull();
        assertThat(materialRepository.findByTenantId(tenant.getId())).hasSize(1);
        assertThat(materialService.findBySku(tenant.getId(), "INS-100")).isPresent();
    }
}
