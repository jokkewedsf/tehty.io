package com.erp.backend.controllers;

import com.erp.backend.entities.Customer;
import com.erp.backend.services.CustomerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/customers")
@PreAuthorize("hasAnyRole('ADMIN','FIELD_WORKER')")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping
    public ResponseEntity<List<CustomerSummary>> listCustomers(@RequestHeader("X-Tenant-Id") Long tenantId) {
        return ResponseEntity.ok(customerService.findAllByTenant(tenantId).stream()
            .map(CustomerSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/search")
    public ResponseEntity<List<CustomerSummary>> searchCustomers(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                        @RequestParam(required = false) String q) {
        return ResponseEntity.ok(customerService.searchByName(tenantId, q).stream()
            .map(CustomerSummary::from)
            .collect(Collectors.toList()));
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<Customer> getCustomer(@RequestHeader("X-Tenant-Id") Long tenantId,
                                              @PathVariable Long customerId) {
        return customerService.findById(tenantId, customerId)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<CustomerSummary> createCustomer(@RequestHeader("X-Tenant-Id") Long tenantId,
                                                 @RequestBody CreateCustomerRequest request) {
        Customer customer = customerService.createCustomer(tenantId, request.name(), request.email(), request.city());
        return ResponseEntity.ok(CustomerSummary.from(customer));
    }

    public record CreateCustomerRequest(String name, String email, String city) {
    }

    public record CustomerSummary(Long id, String name, String type, String status, String email, String city) {
        static CustomerSummary from(Customer customer) {
            return new CustomerSummary(
                customer.getId(),
                customer.getName(),
                customer.getType() == null ? null : customer.getType().name(),
                customer.getStatus() == null ? null : customer.getStatus().name(),
                customer.getEmail(),
                customer.getCity()
            );
        }
    }
}
