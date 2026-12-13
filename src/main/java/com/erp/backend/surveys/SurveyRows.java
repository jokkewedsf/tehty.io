package com.erp.backend.surveys;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** A customer satisfaction survey for a job (V27). */
@Entity(name = "CustomerSurvey")
@Table(name = "customer_surveys")
@Getter
@Setter
public class SurveyRows {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;
    @Column(name = "project_id", nullable = false)
    private Long projectId;
    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;
    @Column(name = "sent_to", length = 320)
    private String sentTo;
    @Column(name = "created_by_name", length = 160)
    private String createdByName;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    /** 1–5 stars. */
    private Integer score;
    /** 0–10: how likely the customer recommends the company. */
    private Integer recommend;
    @Column(length = 2000)
    private String comment;
    @Column(name = "answered_at")
    private Instant answeredAt;
}
