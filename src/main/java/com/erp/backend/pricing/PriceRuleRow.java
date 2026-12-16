package com.erp.backend.pricing;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** price_rules; written with JDBC, mapped so the test database has the table. */
@Entity
@Table(name = "price_rules")
public class PriceRuleRow {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(name = "tenant_id", nullable = false) Long tenantId;
    @Column(name = "customer_id", nullable = false) Long customerId;
    @Column(length = 120) String category;
    @Column(name = "material_id") Long materialId;
    @Column(name = "discount_percent", precision = 5, scale = 2) BigDecimal discountPercent;
    @Column(name = "fixed_price", precision = 12, scale = 2) BigDecimal fixedPrice;
    @Column(length = 200) String note;
    @Column(name = "created_at", nullable = false) Instant createdAt;
}
