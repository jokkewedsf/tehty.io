package com.erp.backend;

import com.erp.backend.entities.Product;
import com.erp.backend.entities.Tenant;
import com.erp.backend.entities.Talo80Category;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.Talo80CategoryRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.PriceImportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class PriceImportServiceTest {

    @Autowired
    private PriceImportService priceImportService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private Talo80CategoryRepository talo80CategoryRepository;

    @Test
    void importCsvShouldCreateTenantScopedProductsAndCategories() {
        Tenant tenant = new Tenant();
        tenant.setName("Demo Builder Oy");
        tenant.setSubdomain("demo-import-1");
        tenant = tenantRepository.save(tenant);

        String csv = "code,name,category,category_code,unit_cost,unit_price,wholesaler\n"
            + "A-100,Wall Panel,Insulation,01,11.50,18.90,Tuotela\n"
            + "A-200,Roof insulation,Insulation,01,13.20,21.50,Tuotela\n";

        PriceImportService.ImportSummary summary = priceImportService.importWholesalerCsv(csv, tenant.getId());

        assertThat(summary.getImportedRows()).isEqualTo(2);
        assertThat(talo80CategoryRepository.findByTenantIdAndCode(tenant.getId(), "01")).isPresent();
        assertThat(productRepository.findByTenantIdAndCode(tenant.getId(), "A-100")).isPresent();
        Product product = productRepository.findByTenantIdAndCode(tenant.getId(), "A-100").orElseThrow();
        assertThat(product.getUnitCost()).isEqualByComparingTo(new BigDecimal("11.50"));
        assertThat(product.getUnitPrice()).isEqualByComparingTo(new BigDecimal("18.90"));
        assertThat(product.getTenant().getId()).isEqualTo(tenant.getId());
        assertThat(product.getCategory().getCode()).isEqualTo("01");
    }

    @Test
    void talo80ImportShouldPersistCategoryTree() {
        Tenant tenant = new Tenant();
        tenant.setName("Talo Operator");
        tenant.setSubdomain("talo-import-1");
        tenant = tenantRepository.save(tenant);

        String csv = "code,title,parent_code,description\n"
            + "01,Insulation,,Main category\n"
            + "0101,Wall Panels,01,Wall panel products\n";

        PriceImportService.ImportSummary summary = priceImportService.importTalo80Csv(csv, tenant.getId());

        assertThat(summary.getImportedRows()).isEqualTo(2);
        assertThat(talo80CategoryRepository.findByTenantIdAndCode(tenant.getId(), "0101")).isPresent();
        Talo80Category child = talo80CategoryRepository.findByTenantIdAndCode(tenant.getId(), "0101").orElseThrow();
        assertThat(child.getParent()).isNotNull();
        assertThat(child.getParent().getCode()).isEqualTo("01");
    }
}
