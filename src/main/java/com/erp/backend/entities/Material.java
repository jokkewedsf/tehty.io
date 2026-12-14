package com.erp.backend.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "materials",
       uniqueConstraints = @UniqueConstraint(name = "uk_material_tenant_sku", columnNames = {"tenant_id", "sku"}))
@Getter
@Setter
@NoArgsConstructor
public class Material {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String sku;

    @Column(length = 100)
    private String category;

    @Column(length = 100)
    private String supplier;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal purchasePrice;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal salesPrice;

    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal vat;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal stockQuantity;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal reorderPoint;

    @Column(length = 500)
    private String notes;


    /** False for a material a field worker added; the office approves it (or merges it into an existing one) (V32). */
    @Column(nullable = false)
    private boolean approved = true;

    @Column(name = "created_by_name", length = 160)
    private String createdByName;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
