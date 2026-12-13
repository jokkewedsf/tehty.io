package com.erp.backend.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The purchase order tables (V21). */
public final class OrderRows {

    private OrderRows() {
    }

    @Entity(name = "PurchaseOrder")
    @Table(name = "purchase_orders", uniqueConstraints = @UniqueConstraint(name = "uk_purchase_orders_number", columnNames = {"tenant_id", "number"}))
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Order {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "project_id", nullable = false)
        private Long projectId;
        @Column(nullable = false, length = 30)
        private String number;
        @Column(name = "supplier_name", nullable = false, length = 160)
        private String supplierName;
        @Column(name = "supplier_email", length = 320)
        private String supplierEmail;
        @Column(name = "delivery_address", length = 300)
        private String deliveryAddress;
        @Column(name = "delivery_date")
        private LocalDate deliveryDate;
        @Column(length = 2000)
        private String notes;
        /** DRAFT, SENT, CONFIRMED, RECEIVED or CANCELLED. */
        @Column(nullable = false, length = 20)
        private String status = "DRAFT";
        @Column(name = "purchase_invoice_id")
        private Long purchaseInvoiceId;
        @Column(name = "created_by_name", length = 120)
        private String createdByName;
        @Column(name = "sent_at")
        private Instant sentAt;
        @Column(name = "received_at")
        private Instant receivedAt;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "updated_at", nullable = false)
        private Instant updatedAt = Instant.now();
    }

    @Entity(name = "PurchaseOrderLine")
    @Table(name = "purchase_order_lines")
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Line {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", nullable = false)
        private Long tenantId;
        @Column(name = "order_id", nullable = false)
        private Long orderId;
        @Column(nullable = false)
        private int position;
        @Column(name = "material_id")
        private Long materialId;
        @Column(nullable = false, length = 300)
        private String description;
        @Column(nullable = false, precision = 12, scale = 3)
        private BigDecimal quantity;
        @Column(length = 20)
        private String unit;
        @Column(name = "unit_price", precision = 12, scale = 2)
        private BigDecimal unitPrice;
    }
}
