package com.erp.backend.entities;

import com.erp.backend.enums.CustomerStatus;
import com.erp.backend.enums.CustomerType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "customers")
@Getter
@Setter
@NoArgsConstructor
public class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerStatus status;

    @Column(length = 500)
    private String description;

    @Column(length = 20)
    private String businessId;

    @Column(length = 100)
    private String website;

    @Column(length = 100)
    private String email;

    @Column(length = 20)
    private String phone;

    @Column(length = 100)
    private String city;

    @Column(length = 500)
    private String address;

    /** Billing address postal code; the street is {@code address} and the town {@code city} (V30). */
    @Column(name = "postal_code", length = 10)
    private String postalCode;

    /** Delivery (work site) address when it differs from the billing address. */
    @Column(name = "delivery_address", length = 500)
    private String deliveryAddress;

    @Column(name = "delivery_postal_code", length = 10)
    private String deliveryPostalCode;

    @Column(name = "delivery_city", length = 100)
    private String deliveryCity;

    /** ISO country code; empty means Finland. */
    @Column(length = 2)
    private String country;

    /** EMAIL, EINVOICE or PAPER; empty means the company default. */
    @Column(name = "invoice_delivery", length = 10)
    private String invoiceDelivery;

    /** Overrides the company's payment term on this customer's invoices. */
    @Column(name = "payment_term_days")
    private Integer paymentTermDays;

    /** fi, sv or en. */
    @Column(name = "invoice_language", length = 2)
    private String invoiceLanguage;

    /** Default markup when supplier costs are billed on to this customer; a job's own value wins. */
    @Column(name = "purchase_margin_percent", precision = 6, scale = 2)
    private java.math.BigDecimal purchaseMarginPercent;

    @Column(length = 2000)
    private String notes;

    /** Verkkolaskuosoite (OVT or IBAN form) and the operator's code, for sending e-invoices (V26). */
    @Column(name = "einvoice_address", length = 40)
    private String einvoiceAddress;

    @Column(name = "einvoice_operator", length = 40)
    private String einvoiceOperator;

    /** Map (V25): where the address is, the address it was looked up for, and AUTO, MANUAL or FAILED. */
    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "geocoded_address", length = 300)
    private String geocodedAddress;

    @Column(name = "geo_source", length = 10)
    private String geoSource;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sales_owner_id")
    private User salesOwner;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Project> projects = new ArrayList<>();

    @OneToMany(mappedBy = "customer", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Quote> quotes = new ArrayList<>();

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
