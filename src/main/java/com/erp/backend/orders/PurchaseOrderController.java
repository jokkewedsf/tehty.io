package com.erp.backend.orders;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.erp.backend.config.CurrentTenant;
import com.erp.backend.entities.User;

/** A job's purchase orders. Rules are in PurchaseOrders. */
@RestController
public class PurchaseOrderController {

    private static final String BASE = "/api/projects/{projectId}/purchase-orders";

    private final PurchaseOrders orders;
    private final CurrentTenant currentTenant;

    public PurchaseOrderController(PurchaseOrders orders, CurrentTenant currentTenant) {
        this.orders = orders;
        this.currentTenant = currentTenant;
    }

    public record StatusChange(String status) {
    }

    public record InvoiceLink(Long purchaseInvoiceId) {
    }

    @GetMapping(BASE)
    public List<PurchaseOrders.OrderView> list(@PathVariable Long projectId) {
        return orders.forJob(user(), projectId);
    }

    @PostMapping(BASE)
    @ResponseStatus(HttpStatus.CREATED)
    public PurchaseOrders.OrderView create(@PathVariable Long projectId, @RequestBody PurchaseOrders.OrderInput input) {
        return orders.create(user(), projectId, input);
    }

    @PutMapping(BASE + "/{orderId}")
    public PurchaseOrders.OrderView update(@PathVariable Long projectId, @PathVariable Long orderId, @RequestBody PurchaseOrders.OrderInput input) {
        return orders.update(user(), projectId, orderId, input);
    }

    @PostMapping(BASE + "/{orderId}/send")
    public PurchaseOrders.OrderView send(@PathVariable Long projectId, @PathVariable Long orderId) {
        return orders.send(user(), projectId, orderId);
    }

    @PostMapping(BASE + "/{orderId}/status")
    public PurchaseOrders.OrderView status(@PathVariable Long projectId, @PathVariable Long orderId, @RequestBody StatusChange change) {
        return orders.setStatus(user(), projectId, orderId, change.status());
    }

    @PostMapping(BASE + "/{orderId}/receive")
    public PurchaseOrders.OrderView receive(@PathVariable Long projectId, @PathVariable Long orderId) {
        return orders.receive(user(), projectId, orderId);
    }

    @PutMapping(BASE + "/{orderId}/invoice")
    public PurchaseOrders.OrderView linkInvoice(@PathVariable Long projectId, @PathVariable Long orderId, @RequestBody InvoiceLink link) {
        return orders.linkInvoice(user(), projectId, orderId, link.purchaseInvoiceId());
    }

    @DeleteMapping(BASE + "/{orderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long projectId, @PathVariable Long orderId) {
        orders.delete(user(), projectId, orderId);
    }

    private User user() {
        return currentTenant.requireUser();
    }
}
