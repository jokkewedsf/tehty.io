package com.erp.backend.services;

import com.erp.backend.entities.Customer;
import com.erp.backend.entities.Material;
import com.erp.backend.entities.WorkType;
import com.erp.backend.entities.Quote;
import com.erp.backend.entities.Tenant;
import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import com.erp.backend.enums.QuoteStatus;
import com.erp.backend.repositories.CustomerRepository;
import com.erp.backend.repositories.MaterialRepository;
import com.erp.backend.repositories.WorkTypeRepository;
import com.erp.backend.repositories.QuoteRepository;
import com.erp.backend.repositories.TenantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
public class QuoteCalculationService {

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.erp.backend.pricing.PriceRules priceRules;


    private final TenantRepository tenantRepository;
    private final MaterialRepository materialRepository;
    private final WorkTypeRepository workTypeRepository;
    private final QuoteRepository quoteRepository;
    private final CustomerRepository customerRepository;

    public QuoteCalculationService(TenantRepository tenantRepository,
                                  MaterialRepository materialRepository,
                                  WorkTypeRepository workTypeRepository,
                                  QuoteRepository quoteRepository,
                                  CustomerRepository customerRepository) {
        this.tenantRepository = tenantRepository;
        this.materialRepository = materialRepository;
        this.workTypeRepository = workTypeRepository;
        this.quoteRepository = quoteRepository;
        this.customerRepository = customerRepository;
    }

    /**
     * Prices a quote: labour is hours × the work type's hourly rate, materials are quantity × sales
     * price from the company's own catalogue, then the margin is added and VAT on top.
     */
    @Transactional
    public Quote createQuote(Long tenantId, QuoteRequest request) {
        return price(tenantId, request, null);
    }

    /**
     * Prices a quote request (tarjouspyyntö) in place: it keeps its number, owner, source and
     * follow-up date, and becomes a draft quote.
     */
    @Transactional
    public Quote priceRequest(Long tenantId, Long requestId, QuoteRequest request) {
        Quote existing = quoteRepository.findByIdAndTenantId(requestId, tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Tarjouspyyntöä ei löydy"));
        if (existing.getStatus() != QuoteStatus.REQUEST) throw new IllegalArgumentException("Tarjous on jo hinnoiteltu");
        return price(tenantId, request, existing);
    }

    /** A request: no prices yet, just who asked for what. */
    @Transactional
    public Quote createRequest(Long tenantId, QuoteRequest request, String description) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        String title = request.title() == null || request.title().isBlank() ? null : request.title().trim();
        if (title == null) throw new IllegalArgumentException("Kirjoita, mitä asiakas pyytää");
        Quote quote = new Quote();
        quote.setTenant(tenant);
        quote.setCustomer(customerFor(tenant, request));
        quote.setQuoteNumber(nextQuoteNumber(tenantId));
        quote.setTitle(title);
        quote.setRequestDescription(description == null || description.isBlank() ? null : description.trim());
        quote.setSubtotal(BigDecimal.ZERO);
        quote.setVat(BigDecimal.ZERO);
        quote.setTotalAmount(BigDecimal.ZERO);
        quote.setLabourAmount(BigDecimal.ZERO);
        quote.setMaterialAmount(BigDecimal.ZERO);
        quote.setTargetMargin(BigDecimal.ZERO);
        quote.setMarginPercent(BigDecimal.ZERO);
        quote.setValidityDate(LocalDate.now(ZoneId.systemDefault()).plusDays(30));
        quote.setDeliveryTerms("Toimitus sovitun aikataulun mukaan");
        quote.setStatus(QuoteStatus.REQUEST);
        quote.setPaymentTerms(CompanyService.paymentTerms(tenant.getPaymentTermDays()));
        quote.setCreatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        quote.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        return quoteRepository.save(quote);
    }

    private Quote price(Long tenantId, QuoteRequest request, Quote existing) {
        Tenant tenant = tenantRepository.findById(tenantId)
            .orElseThrow(() -> new IllegalArgumentException("Yritystä ei löydy"));
        String title = request.title() == null || request.title().isBlank() ? null : request.title().trim();
        if (title == null) throw new IllegalArgumentException("Kirjoita työn kuvaus");

        BigDecimal hours = request.laborHours() == null ? BigDecimal.ZERO : request.laborHours();
        if (hours.signum() < 0) throw new IllegalArgumentException("Työtunnit eivät voi olla negatiiviset");
        BigDecimal laborTotal = BigDecimal.ZERO;
        if (hours.signum() > 0) {
            WorkType workType = request.workTypeId() != null
                ? workTypeRepository.findByIdAndTenantId(request.workTypeId(), tenantId)
                    .orElseThrow(() -> new IllegalArgumentException("Työlajia ei löydy"))
                : workTypeRepository.findByTenantId(tenantId).stream().findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Lisää työlaji asetuksiin ennen tarjousta"));
            laborTotal = FinnishMoney.money(hours.multiply(workType.getHourlyRate()));
        }

        BigDecimal materialTotal = BigDecimal.ZERO;
        // Hinnoittelusäännöt: the customer's agreed material prices count in the quote.
        Customer quoteCustomer = request.customerId() == null ? null : customerRepository.findByIdAndTenantId(request.customerId(), tenantId).orElse(null);
        for (MaterialLine line : request.lines() == null ? List.<MaterialLine>of() : request.lines()) {
            if (line.materialId() == null) continue;
            Material material = materialRepository.findByIdAndTenantId(line.materialId(), tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Materiaalia ei löydy"));
            BigDecimal quantity = line.quantity() == null ? BigDecimal.ONE : line.quantity();
            if (quantity.signum() <= 0) throw new IllegalArgumentException("Materiaalin määrän on oltava yli 0");
            materialTotal = materialTotal.add(quantity.multiply(priceRules == null ? material.getSalesPrice() : priceRules.priceFor(tenantId, quoteCustomer, material)));
        }
        materialTotal = FinnishMoney.money(materialTotal);
        if (laborTotal.signum() == 0 && materialTotal.signum() == 0) {
            throw new IllegalArgumentException("Lisää tarjoukseen työtunteja tai materiaaleja");
        }

        BigDecimal subtotal = FinnishMoney.money(materialTotal.add(laborTotal));
        BigDecimal marginPercent = request.marginPercent() == null ? BigDecimal.ZERO : request.marginPercent();
        if (marginPercent.signum() < 0) throw new IllegalArgumentException("Kate ei voi olla negatiivinen");
        BigDecimal marginAmount = FinnishMoney.money(subtotal.multiply(marginPercent).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        BigDecimal net = FinnishMoney.money(subtotal.add(marginAmount));
        BigDecimal vat = FinnishMoney.money(net.multiply(FinnishMoney.VAT_RATE));
        BigDecimal totalAmount = FinnishMoney.money(net.add(vat));

        Quote quote = existing == null ? new Quote() : existing;
        quote.setTenant(tenant);
        if (existing == null || request.customerId() != null || (request.clientName() != null && !request.clientName().isBlank())) {
            quote.setCustomer(customerFor(tenant, request));
        }
        if (existing == null) quote.setQuoteNumber(nextQuoteNumber(tenantId));
        quote.setTitle(title);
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
        if (existing == null) quote.setCreatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        quote.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        return quoteRepository.save(quote);
    }

    /** TAR-1001, TAR-1002… per company, continuing from the highest number already used. */
    private String nextQuoteNumber(Long tenantId) {
        long next = quoteRepository.findByTenantId(tenantId).stream()
            .map(Quote::getQuoteNumber)
            .filter(number -> number != null && number.startsWith("TAR-"))
            .map(number -> number.substring(4).replaceAll("\\D", ""))
            .filter(digits -> !digits.isEmpty() && digits.length() < 10)
            .mapToLong(Long::parseLong)
            .max()
            .orElse(1000L) + 1;
        return "TAR-" + next;
    }

    private Customer customerFor(Tenant tenant, QuoteRequest request) {
        if (request.customerId() != null) {
            return customerRepository.findByIdAndTenantId(request.customerId(), tenant.getId())
                .orElseThrow(() -> new IllegalArgumentException("Asiakasta ei löydy"));
        }
        String name = request.clientName() == null ? "" : request.clientName().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Valitse tai kirjoita asiakas");
        return findOrCreateCustomer(tenant, name);
    }

    public record MaterialLine(Long materialId, BigDecimal quantity) {
    }

    public record QuoteRequest(Long customerId, String clientName, String title, Long workTypeId, BigDecimal laborHours,
                               List<MaterialLine> lines, BigDecimal marginPercent) {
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
