package com.erp.backend.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "work_types",
       uniqueConstraints = {
           @UniqueConstraint(columnNames = {"tenant_id", "code"})
       })
@Getter
@Setter
@NoArgsConstructor
public class WorkType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String code;

    @Column(precision = 19, scale = 4, nullable = false)
    private BigDecimal hourlyRate;

    @Column(precision = 19, scale = 4, nullable = false)
    private BigDecimal costRate;

    @Column(nullable = false)
    private boolean billable = true;

    @Column(length = 500)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (name == null || name.isBlank()) {
            name = "Unnamed work type";
        }
        if (code == null || code.isBlank()) {
            code = "WT-" + System.currentTimeMillis();
        }
        if (hourlyRate == null) {
            hourlyRate = BigDecimal.ZERO;
        }
        if (costRate == null) {
            costRate = BigDecimal.ZERO;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}