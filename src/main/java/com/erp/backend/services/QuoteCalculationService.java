package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Product;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.ProductRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
public class QuoteCalculationService {

    private final TenantRepository tenantRepository;
    private final ProductRepository productRepository;
    private final QuoteRepository quoteRepository;
    private final CustomerRepository customerRepository;

    public QuoteCalculationService(TenantRepository tenantRepository,
                                  ProductRepository productRepository,
                                  QuoteRepository quoteRepository,
                                  CustomerRepository customerRepository) {
        this.tenantRepository = tenantRepository;
        this.productRepository = productRepository;
        this.quoteRepository = quoteRepository;
        this.customerRepository = customerRepository;
    }

    @Transactional
    public Quote createQuote(Long tenantId,
                            String clientName,
                            String projectDescription,
                            String productCode,
                            int quantity,
                            int laborHours,
                            BigDecimal targetMarginPercent) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        Product product = productRepository.findByTenantIdAndCode(tenantId, productCode)
            .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productCode));

        BigDecimal unitPrice = product.getUnitPrice();
        BigDecimal materialTotal = FinnishMoney.money(unitPrice.multiply(BigDecimal.valueOf(quantity)));
        BigDecimal laborRate = new BigDecimal("58.50");
        BigDecimal laborTotal = FinnishMoney.money(laborRate.multiply(BigDecimal.valueOf(laborHours)));
        BigDecimal subtotal = FinnishMoney.money(materialTotal.add(laborTotal));
        BigDecimal marginPercent = targetMarginPercent == null ? BigDecimal.ZERO : targetMarginPercent;
        BigDecimal marginAmount = FinnishMoney.money(subtotal.multiply(marginPercent).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        BigDecimal net = FinnishMoney.money(subtotal.add(marginAmount));
        BigDecimal vat = FinnishMoney.money(net.multiply(FinnishMoney.VAT_RATE));
        BigDecimal totalAmount = FinnishMoney.money(net.add(vat));

        String normalizedClient = clientName == null || clientName.isBlank() ? "Asiakas" : clientName.trim();
        String projectTitle = projectDescription == null || projectDescription.isBlank() ? "Työ" : projectDescription.trim();
        Customer customer = findOrCreateCustomer(tenant, normalizedClient);

        Quote quote = new Quote();
        quote.setTenant(tenant);
        quote.setCustomer(customer);
        quote.setQuoteNumber("Q-" + System.currentTimeMillis());
        quote.setTitle(projectTitle);
        quote.setSubtotal(subtotal);
        quote.setVat(vat);
        quote.setTotalAmount(totalAmount);
        quote.setLabourAmount(laborTotal);
        quote.setMaterialAmount(materialTotal);
        quote.setTargetMargin(marginAmount);
        quote.setMarginPercent(marginPercent);
        quote.setValidityDate(LocalDate.now(ZoneId.systemDefault()).plusDays(30));
        quote.setStatus(QuoteStatus.DRAFT);
        quote.setPaymentTerms(CompanyService.paymentTerms(tenant.getPaymentTermDays()));
        quote.setDeliveryTerms("Toimitus sovitun aikataulun mukaan");
        quote.setCreatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        quote.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));

        return quoteRepository.save(quote);
    }

    private Customer findOrCreateCustomer(Tenant tenant, String clientName) {
        return customerRepository.findByTenantId(tenant.getId()).stream()
            .filter(customer -> customer.getName().equalsIgnoreCase(clientName))
            .findFirst()
            .orElseGet(() -> {
                Customer customer = new Customer();
                customer.setTenant(tenant);
                customer.setName(clientName);
                customer.setType(CustomerType.COMPANY);
                customer.setStatus(CustomerStatus.ACTIVE);
                return customerRepository.save(customer);
            });
    }
}
