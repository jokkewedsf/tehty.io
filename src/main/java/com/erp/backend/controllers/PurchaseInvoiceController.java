package com.erp.backend.controllers;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.PurchaseAllocation;
import com.erp.backend.entities.PurchaseInvoice;
import com.erp.backend.services.PurchaseInvoiceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Supplier invoices and their split over projects. Admins only. */
@RestController
@RequestMapping("/api/purchase-invoices")
@PreAuthorize("hasRole('OFFICE')")
public class PurchaseInvoiceController {

    private final PurchaseInvoiceService service;
    private final CurrentTenant currentTenant;

    public PurchaseInvoiceController(PurchaseInvoiceService service, CurrentTenant currentTenant) {
        this.service = service;
        this.currentTenant = currentTenant;
    }

    @GetMapping
    public List<PurchaseInvoiceSummary> list() {
        return service.list(tenantId()).stream().map(PurchaseInvoiceSummary::from).toList();
    }

    @GetMapping("/{id}")
    public PurchaseInvoiceSummary get(@PathVariable Long id) {
        return PurchaseInvoiceSummary.from(service.get(tenantId(), id));
    }

    @PostMapping
    public ResponseEntity<PurchaseInvoiceSummary> create(@RequestBody PurchaseInvoiceService.InvoiceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(PurchaseInvoiceSummary.from(service.create(tenantId(), request)));
    }

    @PutMapping("/{id}")
    public PurchaseInvoiceSummary update(@PathVariable Long id, @RequestBody PurchaseInvoiceService.InvoiceRequest request) {
        return PurchaseInvoiceSummary.from(service.update(tenantId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(tenantId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/allocations")
    public PurchaseInvoiceSummary allocate(@PathVariable Long id, @RequestBody PurchaseInvoiceService.AllocationRequest request) {
        return PurchaseInvoiceSummary.from(service.allocate(tenantId(), id, request));
    }

    @PatchMapping("/{id}/allocations/{allocationId}")
    public PurchaseInvoiceSummary setBilling(@PathVariable Long id, @PathVariable Long allocationId, @RequestBody BillingRequest request) {
        return PurchaseInvoiceSummary.from(service.setBilling(tenantId(), id, allocationId, request.billable(), request.markupPercent()));
    }

    @DeleteMapping("/{id}/allocations/{allocationId}")
    public PurchaseInvoiceSummary removeAllocation(@PathVariable Long id, @PathVariable Long allocationId) {
        return PurchaseInvoiceSummary.from(service.removeAllocation(tenantId(), id, allocationId));
    }

    private Long tenantId() {
        return currentTenant.requireUser().getTenant().getId();
    }

    public record BillingRequest(Boolean billable, BigDecimal markupPercent) {
    }

    public record AllocationSummary(Long id, Long projectId, String projectCode, String projectName, Long budgetLineId,
                                    String budgetLineCode, String budgetLineName, BigDecimal amount, String description,
                                    boolean billable, BigDecimal markupPercent, String billedOnInvoice) {
        static AllocationSummary from(PurchaseAllocation allocation) {
            var line = allocation.getBudgetLine();
            return new AllocationSummary(allocation.getId(), allocation.getProject().getId(), allocation.getProject().getCode(),
                allocation.getProject().getName(), line == null ? null : line.getId(), line == null ? null : line.getCode(),
                line == null ? null : line.getName(), allocation.getAmount(), allocation.getDescription(),
                allocation.isBillable(), allocation.getMarkupPercent(),
                allocation.getInvoice() == null ? null : allocation.getInvoice().getNumber());
        }
    }

    /** status: OPEN (nothing allocated), PARTIAL or ALLOCATED. */
    public record PurchaseInvoiceSummary(Long id, String supplierName, String supplierBusinessId, String invoiceNumber,
                                         LocalDate invoiceDate, LocalDate dueDate, BigDecimal netAmount, BigDecimal vatAmount,
                                         BigDecimal total, boolean reverseCharge, String description,
                                         BigDecimal allocatedAmount, BigDecimal unallocatedAmount, String status,
                                         List<AllocationSummary> allocations, String supplierIban, String supplierBic, String paymentReference,
                                         String paymentStatus, String approvedByName, LocalDate paidOn) {
        static PurchaseInvoiceSummary from(PurchaseInvoice invoice) {
            BigDecimal allocated = invoice.allocatedAmount();
            BigDecimal unallocated = invoice.getNetAmount().subtract(allocated);
            String status = allocated.signum() == 0 ? "OPEN" : unallocated.signum() == 0 ? "ALLOCATED" : "PARTIAL";
            return new PurchaseInvoiceSummary(invoice.getId(), invoice.getSupplierName(), invoice.getSupplierBusinessId(),
                invoice.getInvoiceNumber(), invoice.getInvoiceDate(), invoice.getDueDate(), invoice.getNetAmount(),
                invoice.getVatAmount(), invoice.total(), invoice.isReverseCharge(), invoice.getDescription(),
                allocated, unallocated, status, invoice.getAllocations().stream().map(AllocationSummary::from).toList(),
                invoice.getSupplierIban(), invoice.getSupplierBic(), invoice.getPaymentReference(), invoice.getPaymentStatus(),
                invoice.getApprovedByName(), invoice.getPaidOn());
        }
    }
}
