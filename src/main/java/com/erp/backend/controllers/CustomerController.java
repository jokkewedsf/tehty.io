package com.erp.backend.controllers;

import com.erp.backend.config.CompanyId;
import com.erp.backend.entities.Customer;
import com.erp.backend.services.CustomerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/customers")
@PreAuthorize("hasRole('TECHNICIAN')")
public class CustomerController {

    private final CustomerService customerService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.erp.backend.services.CompanyLookup companyLookup;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping
    public ResponseEntity<List<CustomerSummary>> listCustomers(@CompanyId Long tenantId) {
        return ResponseEntity.ok(customerService.findAllByTenant(tenantId).stream()
            .map(CustomerSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/search")
    public ResponseEntity<List<CustomerSummary>> searchCustomers(@CompanyId Long tenantId,
                                                        @RequestParam(required = false) String q) {
        return ResponseEntity.ok(customerService.searchByName(tenantId, q).stream()
            .map(CustomerSummary::from)
            .collect(Collectors.toList()));
    }

    /** Company details by Y-tunnus from the Trade Register, to fill the customer card. Nothing is saved. */
    @GetMapping("/lookup")
    public ResponseEntity<com.erp.backend.services.CompanyLookup.Company> lookup(@RequestParam String businessId) {
        return companyLookup.find(businessId).map(ResponseEntity::ok)
            .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Y-tunnuksella ei löytynyt yritystä."));
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<CustomerSummary> getCustomer(@CompanyId Long tenantId,
                                              @PathVariable Long customerId) {
        return customerService.findById(tenantId, customerId)
            .map(customer -> ResponseEntity.ok(CustomerSummary.from(customer)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<CustomerSummary> createCustomer(@CompanyId Long tenantId,
                                                 @RequestBody CreateCustomerRequest request) {
        Customer customer = customerService.createCustomer(tenantId, request.name(), request.email(), request.city());
        if (request.phone() != null || request.address() != null || request.businessId() != null || request.type() != null) {
            customer = customerService.updateCustomer(tenantId, customer.getId(), request.name(), request.email(),
                request.phone(), request.city(), request.address(), request.businessId(), request.type());
        }
        if (request.einvoiceAddress() != null || request.einvoiceOperator() != null) {
            customer = customerService.setEinvoice(tenantId, customer.getId(), request.einvoiceAddress(), request.einvoiceOperator());
        }
        if (request.hasDetails()) customer = customerService.setDetails(tenantId, customer.getId(), request.details());
        if (request.billing() != null) customer = customerService.setBilling(tenantId, customer.getId(), request.billing());
        return ResponseEntity.ok(CustomerSummary.from(customer));
    }

    @PutMapping("/{customerId}")
    public ResponseEntity<CustomerSummary> updateCustomer(@CompanyId Long tenantId,
                                                          @PathVariable Long customerId,
                                                          @RequestBody CreateCustomerRequest request) {
        Customer customer = customerService.updateCustomer(tenantId, customerId, request.name(), request.email(),
            request.phone(), request.city(), request.address(), request.businessId(), request.type());
        if (request.einvoiceAddress() != null || request.einvoiceOperator() != null) {
            customer = customerService.setEinvoice(tenantId, customerId, request.einvoiceAddress(), request.einvoiceOperator());
        }
        if (request.hasDetails()) customer = customerService.setDetails(tenantId, customer.getId(), request.details());
        if (request.billing() != null) customer = customerService.setBilling(tenantId, customer.getId(), request.billing());
        return ResponseEntity.ok(CustomerSummary.from(customer));
    }

    public record CreateCustomerRequest(String name, String email, String phone, String city, String address, String businessId, String type,
                                        String einvoiceAddress, String einvoiceOperator,
                                        String postalCode, String deliveryAddress, String deliveryPostalCode, String deliveryCity, String country,
                                        String invoiceDelivery, Integer paymentTermDays, String invoiceLanguage, java.math.BigDecimal purchaseMarginPercent,
                                        String notes, CustomerService.Billing billing) {
        CustomerService.Details details() {
            return new CustomerService.Details(postalCode, deliveryAddress, deliveryPostalCode, deliveryCity, country, invoiceDelivery, paymentTermDays,
                invoiceLanguage, purchaseMarginPercent, notes);
        }

        boolean hasDetails() {
            return postalCode != null || deliveryAddress != null || deliveryPostalCode != null || deliveryCity != null || country != null
                || invoiceDelivery != null || paymentTermDays != null || invoiceLanguage != null || purchaseMarginPercent != null || notes != null;
        }
    }

    public record CustomerSummary(Long id, String name, String type, String status, String email, String phone, String city, String address, String businessId,
                                  String einvoiceAddress, String einvoiceOperator, String postalCode, String deliveryAddress, String deliveryPostalCode,
                                  String deliveryCity, String country, String invoiceDelivery, Integer paymentTermDays, String invoiceLanguage,
                                  java.math.BigDecimal purchaseMarginPercent, String notes, CustomerService.Billing billing) {
        static CustomerSummary from(Customer customer) {
            return new CustomerSummary(
                customer.getId(),
                customer.getName(),
                customer.getType() == null ? null : customer.getType().name(),
                customer.getStatus() == null ? null : customer.getStatus().name(),
                customer.getEmail(),
                customer.getPhone(),
                customer.getCity(),
                customer.getAddress(),
                customer.getBusinessId(),
                customer.getEinvoiceAddress(),
                customer.getEinvoiceOperator(),
                customer.getPostalCode(),
                customer.getDeliveryAddress(),
                customer.getDeliveryPostalCode(),
                customer.getDeliveryCity(),
                customer.getCountry(),
                customer.getInvoiceDelivery(),
                customer.getPaymentTermDays(),
                customer.getInvoiceLanguage(),
                customer.getPurchaseMarginPercent(),
                customer.getNotes(),
                CustomerService.Billing.of(customer)
            );
        }
    }
}
