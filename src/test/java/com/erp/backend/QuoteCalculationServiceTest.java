package com.erp.backend;

import com.erp.backend.entities.Product;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.QuoteCalculationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class QuoteCalculationServiceTest {

    @Autowired
    private QuoteCalculationService quoteCalculationService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private QuoteRepository quoteRepository;

    @Test
    void calculateShouldCreateQuoteWithExpectedTotalAndMargin() {
        Tenant tenant = new Tenant();
        tenant.setName("Margin Test Oy");
        tenant.setSubdomain("margin-test");
        tenant = tenantRepository.save(tenant);

        Product product = new Product();
        product.setTenant(tenant);
        product.setCode("MAT-10");
        product.setName("Insulation Pack");
        product.setTalo80Category("01");
        product.setUnitCost(new BigDecimal("30.00"));
        product.setUnitPrice(new BigDecimal("55.00"));
        product.setWholesalerName("Test Supplier");
        productRepository.save(product);

        Quote quote = quoteCalculationService.createQuote(
            tenant.getId(),
            "Client A",
            "Roof replacement",
            "MAT-10",
            4,
            8,
            new BigDecimal("20")
        );

        assertThat(quote.getTotalAmount()).isEqualByComparingTo(new BigDecimal("1036.13"));
        assertThat(quote.getVat()).isEqualByComparingTo(new BigDecimal("210.53"));
        assertThat(quote.getTargetMargin()).isEqualByComparingTo(new BigDecimal("137.60"));
        assertThat(quote.getMarginPercent()).isEqualByComparingTo(new BigDecimal("20"));
        assertThat(quote.getStatus()).isEqualTo(QuoteStatus.DRAFT);
        assertThat(quoteRepository.findById(quote.getId())).isPresent();
    }

    @Test
    void quoteLookupShouldBeRestrictedToTenant() {
        Tenant tenant = new Tenant();
        tenant.setName("Tenant A");
        tenant.setSubdomain("tenant-a");
        tenant = tenantRepository.save(tenant);

        Tenant otherTenant = new Tenant();
        otherTenant.setName("Tenant B");
        otherTenant.setSubdomain("tenant-b");
        otherTenant = tenantRepository.save(otherTenant);

        Product product = new Product();
        product.setTenant(tenant);
        product.setCode("MAT-20");
        product.setName("Facade Panel");
        product.setTalo80Category("02");
        product.setUnitCost(new BigDecimal("25.00"));
        product.setUnitPrice(new BigDecimal("60.00"));
        product.setWholesalerName("Supplier");
        productRepository.save(product);

        Quote quote = quoteCalculationService.createQuote(
            tenant.getId(),
            "Client B",
            "Facade work",
            "MAT-20",
            2,
            6,
            new BigDecimal("15")
        );

        assertThat(quoteRepository.findByIdAndTenantId(quote.getId(), tenant.getId())).isPresent();
        assertThat(quoteRepository.findByIdAndTenantId(quote.getId(), otherTenant.getId())).isEmpty();
    }
}
