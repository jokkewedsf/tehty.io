package com.erp.backend.messages;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** An email sent to a job's customer from the job page (V28). */
@Entity(name = "CustomerMessage")
@Table(name = "customer_messages")
@Getter
@Setter
public class CustomerMessageRows {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;
    @Column(name = "project_id", nullable = false)
    private Long projectId;
    @Column(nullable = false, length = 20)
    private String kind;
    @Column(nullable = false, length = 320)
    private String recipient;
    @Column(nullable = false, length = 200)
    private String subject;
    @Column(nullable = false, length = 4000)
    private String body;
    @Column(name = "sent_by_name", length = 160)
    private String sentByName;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
