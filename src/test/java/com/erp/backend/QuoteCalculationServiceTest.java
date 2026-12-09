package com.erp.backend;

import com.erp.backend.entities.Material;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import com.erp.backend.services.QuoteCalculationService;
import com.erp.backend.services.QuoteCalculationService.MaterialLine;
import com.erp.backend.services.QuoteCalculationService.QuoteRequest;
import com.erp.backend.services.WorkTypeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class QuoteCalculationServiceTest {

    @Autowired
    private QuoteCalculationService quoteCalculationService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private MaterialRepository materialRepository;

    @Autowired
    private QuoteRepository quoteRepository;

    @Autowired
    private WorkTypeService workTypeService;

    @Test
    void pricesLabourAtTheWorkTypeRateAndMaterialsFromTheCatalogue() {
        Tenant tenant = company();
        var install = workTypeService.createWorkType(tenant.getId(), "Asennus", null, new BigDecimal("60.00"), new BigDecimal("35.00"), true, null);
        Material pipe = material(tenant, "Putki", "P-1", "12.50");
        Material valve = material(tenant, "Venttiili", "V-1", "40.00");

        // 7.5 h × 60 € = 450 €; 4 × 12.50 + 2 × 40 = 130 €; 20 % margin on 580 € = 116 €; VAT 25.5 % on 696 €.
        Quote quote = quoteCalculationService.createQuote(tenant.getId(), new QuoteRequest(null, "Asunto Oy Koivu", "Patterien vaihto",
            install.getId(), new BigDecimal("7.5"),
            List.of(new MaterialLine(pipe.getId(), new BigDecimal("4")), new MaterialLine(valve.getId(), new BigDecimal("2"))),
            new BigDecimal("20")));

        assertThat(quote.getLabourAmount()).isEqualByComparingTo("450.00");
        assertThat(quote.getMaterialAmount()).isEqualByComparingTo("130.00");
        assertThat(quote.getTargetMargin()).isEqualByComparingTo("116.00");
        assertThat(quote.getVat()).isEqualByComparingTo("177.48");
        assertThat(quote.getTotalAmount()).isEqualByComparingTo("873.48");
        assertThat(quote.getStatus()).isEqualTo(QuoteStatus.DRAFT);
        assertThat(quote.getCustomer().getName()).isEqualTo("Asunto Oy Koivu");
    }

    @Test
    void quoteNumbersRunPerCompany() {
        Tenant first = company();
        Tenant second = company();
        workTypeService.createDefaults(first.getId());
        workTypeService.createDefaults(second.getId());
        QuoteRequest labourOnly = new QuoteRequest(null, "Asiakas", "Huolto", null, BigDecimal.ONE, List.of(), null);

        assertThat(quoteCalculationService.createQuote(first.getId(), labourOnly).getQuoteNumber()).isEqualTo("TAR-1001");
        assertThat(quoteCalculationService.createQuote(first.getId(), labourOnly).getQuoteNumber()).isEqualTo("TAR-1002");
        assertThat(quoteCalculationService.createQuote(second.getId(), labourOnly).getQuoteNumber()).isEqualTo("TAR-1001");
    }

    @Test
    void anotherCompanysMaterialCannotBeQuotedAndEmptyQuotesAreRefused() {
        Tenant tenant = company();
        Tenant other = company();
        workTypeService.createDefaults(tenant.getId());
        Material theirs = material(other, "Heidän putki", "X-1", "10.00");

        assertThatThrownBy(() -> quoteCalculationService.createQuote(tenant.getId(), new QuoteRequest(null, "A", "Työ", null,
            BigDecimal.ZERO, List.of(new MaterialLine(theirs.getId(), BigDecimal.ONE)), null)))
            .hasMessage("Materiaalia ei löydy");
        assertThatThrownBy(() -> quoteCalculationService.createQuote(tenant.getId(), new QuoteRequest(null, "A", "Työ", null,
            BigDecimal.ZERO, List.of(), null)))
            .hasMessage("Lisää tarjoukseen työtunteja tai materiaaleja");
        Quote quote = quoteCalculationService.createQuote(tenant.getId(), new QuoteRequest(null, "A", "Työ", null, BigDecimal.ONE, List.of(), null));
        assertThat(quoteRepository.findByIdAndTenantId(quote.getId(), other.getId())).isEmpty();
    }

    private Tenant company() {
        Tenant tenant = new Tenant();
        tenant.setName("Tarjous " + UUID.randomUUID());
        tenant.setSubdomain("tarjous-" + UUID.randomUUID());
        return tenantRepository.save(tenant);
    }

    private Material material(Tenant tenant, String name, String sku, String salesPrice) {
        Material material = new Material();
        material.setTenant(tenant);
        material.setName(name);
        material.setSku(sku);
        material.setCategory("LVI");
        material.setPurchasePrice(new BigDecimal("1.00"));
        material.setSalesPrice(new BigDecimal(salesPrice));
        material.setVat(new BigDecimal("25.5"));
        material.setStockQuantity(BigDecimal.TEN);
        material.setReorderPoint(BigDecimal.ONE);
        material.setCreatedAt(LocalDateTime.now());
        material.setUpdatedAt(LocalDateTime.now());
        return materialRepository.save(material);
    }
}
