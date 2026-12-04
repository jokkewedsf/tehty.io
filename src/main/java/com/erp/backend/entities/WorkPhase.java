package com.erp.backend.entities;

import com.erp.backend.enums.WorkPhaseStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "work_phases")
@Getter
@Setter
@NoArgsConstructor
public class WorkPhase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal plannedHours;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal actualHours;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WorkPhaseStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;
}
