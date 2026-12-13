package com.erp.backend.entities;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** An extra address of a company: an earlier slug (ALIAS) or its own domain (CUSTOM). */
@Entity
@Table(name = "tenant_domains")
@Getter
@Setter
@NoArgsConstructor
public class TenantDomain {

    public enum Kind { ALIAS, CUSTOM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    /** For ALIAS the earlier slug, for CUSTOM the full host name. */
    @Column(nullable = false, length = 253)
    private String domain;

    @Column(length = 64)
    private String verificationToken;

    private Instant verifiedAt;

    @Column(nullable = false)
    private Instant createdAt;
}
