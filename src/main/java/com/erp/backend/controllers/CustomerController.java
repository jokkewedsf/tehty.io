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
        return ResponseEntity.ok(CustomerSummary.from(customer));
    }

    public record CreateCustomerRequest(String name, String email, String phone, String city, String address, String businessId, String type,
                                        String einvoiceAddress, String einvoiceOperator) {
    }

    public record CustomerSummary(Long id, String name, String type, String status, String email, String phone, String city, String address, String businessId,
                                  String einvoiceAddress, String einvoiceOperator) {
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
                customer.getEinvoiceOperator()
            );
        }
    }
}
