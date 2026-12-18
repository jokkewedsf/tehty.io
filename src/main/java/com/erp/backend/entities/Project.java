package com.erp.backend.entities;

import com.erp.backend.enums.ProjectStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "projects")
@Getter
@Setter
@NoArgsConstructor
public class Project {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 40)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String clientName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProjectStatus status;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal budget;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal realizedCost;

    @Column(precision = 5, scale = 2)
    private BigDecimal progressPercent;

    @Column(length = 500)
    private String description;

    @Column(length = 500)
    private String siteAddress;

    /** Business division (toimiala) from Asetukset, for grouping jobs (V34). */
    @Column(length = 60)
    private String division;

    /** Calendar category from Asetukset (Suunnittelu, Asennustyö …); its colour shows in the schedule. */
    @Column(length = 40)
    private String category;

    /** Map (V25): where the address is, the address it was looked up for, and AUTO, MANUAL or FAILED. */
    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "geocoded_address", length = 300)
    private String geocodedAddress;

    @Column(name = "geo_source", length = 10)
    private String geoSource;

    private Long technicianId;

    private LocalDateTime scheduledStart;

    private LocalDateTime scheduledEnd;

    @Column(length = 20)
    private String visitStatus;

    @Column(length = 4000)
    private String fieldNotes;

    @Column(columnDefinition = "text")
    private String checklistJson;

    @Column(columnDefinition = "text")
    private String photosJson;

    @Column(columnDefinition = "text")
    private String signatureData;

    private String signatureName;

    private LocalDateTime signedAt;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    /** The main job, when this is a sub-job. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private Project parent;

    /** Hash of the customer's complaint link token (see JobComplaints); null when no link was made. */
    @Column(name = "complaint_token_hash", length = 64)
    private String complaintTokenHash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_manager_id")
    private User projectManager;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        updatedByName = currentUserName();
        if (status == null) {
            status = com.erp.backend.enums.ProjectStatus.LEAD;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
        String by = currentUserName();
        if (by != null) updatedByName = by;
    }

    /** The signed-in person making the change; background work leaves the last name as it was. */
    private static String currentUserName() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof User user)) return null;
        String name = ((user.getFirstName() == null ? "" : user.getFirstName()) + " " + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return name.isEmpty() ? null : (name.length() > 120 ? name.substring(0, 120) : name);
    }

    @Column(name = "updated_by_name", length = 120)
    private String updatedByName;

    /** The customer's site (kohde) the job is at, and the service contract that created it. */
    @Column(name = "site_id")
    private Long siteId;

    @Column(name = "contract_id")
    private Long contractId;

    public String getUpdatedByName() {
        return updatedByName;
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private com.erp.backend.enums.BillingMode billingMode = com.erp.backend.enums.BillingMode.TIME_AND_MATERIAL;

    /** For fixed-price jobs: share of the price that is work, for the household tax credit. */
    private Integer workSharePercent;

    // ---- Jobi's project form (V50) ----
    /** Sopimuksen arvo (Arvo): what the job is worth to the customer, apart from the cost budget. */
    @Column(name = "contract_value", precision = 14, scale = 2)
    private BigDecimal contractValue;
    /** Projektinumero: the customer's or the company's own number for the job (the code stays TY-…). */
    @Column(name = "project_number", length = 60)
    private String projectNumber;
    /** Toimitusaika. */
    @Column(name = "delivery_date")
    private LocalDate deliveryDate;
    /** Laskutusviite: the buyer's reference, put on the job's invoices. */
    @Column(name = "buyer_reference", length = 70)
    private String buyerReference;
    /** Ostolaskuviite: the reference suppliers put on purchase invoices; an incoming e-invoice with it is booked to the job. */
    @Column(name = "purchase_reference", length = 70)
    private String purchaseReference;
    /** Työlajien rajaus: work type ids hours may be logged with, comma-separated; empty = all. */
    @Column(name = "allowed_work_types", length = 500)
    private String allowedWorkTypes;
    /** Seurantakoodit / dimensiot as JSON: [{"name":"Kustannuspaikka","value":"120"}]. */
    @Column(name = "tracking_codes", length = 2000)
    private String trackingCodes;
    /** Työnjohtaja (a user); the project manager is projectManager. */
    @Column(name = "foreman_id")
    private Long foremanId;
    /** On-site contact phone and e-mail (Yhteystiedot). */
    @Column(name = "contact_phone", length = 40)
    private String contactPhone;
    @Column(name = "contact_email", length = 200)
    private String contactEmail;
    /** The job's own purchase margin and how it is counted (MARKUP or MARGIN); before the customer's. */
    @Column(name = "purchase_margin_percent", precision = 6, scale = 2)
    private BigDecimal purchaseMarginPercent;
    @Column(name = "margin_method", length = 10)
    private String marginMethod;
}
