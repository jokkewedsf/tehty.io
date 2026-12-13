package com.erp.backend.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import java.time.Instant;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Entity
@Table(name = "tenants")
@NoArgsConstructor
public class Tenant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Getter
    private Long id;

    @Column(nullable = false, unique = true)
    @Getter
    @Setter
    private String name;

    @Column(nullable = false, unique = true)
    @Getter
    @Setter
    private String subdomain;

    @Column(length = 20)
    @Getter
    @Setter
    private String businessId;

    @Column(length = 200)
    @Getter
    @Setter
    private String streetAddress;

    @Column(length = 10)
    @Getter
    @Setter
    private String postalCode;

    @Column(length = 100)
    @Getter
    @Setter
    private String city;

    @Column(length = 200)
    @Getter
    @Setter
    private String email;

    @Column(length = 50)
    @Getter
    @Setter
    private String phone;

    /** Finnish IBAN, stored without spaces. Invoices cannot be created without it. */
    @Column(length = 34)
    @Getter
    @Setter
    private String iban;

    @Column(length = 11)
    @Getter
    @Setter
    private String bic;

    @Column(nullable = false)
    @Getter
    @Setter
    private int paymentTermDays = 14;

    /** One line for documents, e.g. "Käenkuja 4, 00500 Helsinki". */
    public String postalAddress() {
        String place = String.join(" ", nonBlank(postalCode), nonBlank(city)).trim();
        String street = nonBlank(streetAddress);
        if (street.isEmpty()) return place;
        return place.isEmpty() ? street : street + ", " + place;
    }

    private static String nonBlank(String value) {
        return value == null ? "" : value.trim();
    }

    /** ACTIVE works normally; SUSPENDED and DELETED lock everyone out (see platform administration). */
    public enum Status { ACTIVE, SUSPENDED, DELETED }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Getter
    @Setter
    private Status status = Status.ACTIVE;

    /** TRIAL until a paid plan is chosen (plans and limits come with billing). */
    @Column(nullable = false, length = 20)
    @Getter
    @Setter
    private String plan = "TRIAL";

    @Getter
    @Setter
    private Instant trialEndsAt;

    @Getter
    @Setter
    private Instant createdAt;

    @Getter
    @Setter
    private Instant suspendedAt;

    @Column(length = 500)
    @Getter
    @Setter
    private String suspendedReason;

    @Getter
    @Setter
    private Instant deletedAt;

    /** The company's logo as a data URL (image), or null. */
    @Column(columnDefinition = "text")
    @Getter
    @Setter
    private String logoDataUrl;

    /** A sales demo: its own company with sample data, purged when it expires. */
    @Getter
    @Setter
    private boolean demo;

    @Column(length = 20)
    @Getter
    @Setter
    private String demoIndustry;

    @Getter
    @Setter
    private Instant demoExpiresAt;

    @Column(length = 64)
    @Getter
    @Setter
    private String demoShareTokenHash;

    @Column(columnDefinition = "text")
    @Getter
    @Setter
    private String demoSeed;

    /** MONTHLY or YEARLY (docs/PRICING.md: yearly is ten months' price). */
    @Column(name = "billing_interval", nullable = false, length = 10)
    @Getter
    @Setter
    private String billingInterval = "MONTHLY";

    /** Buy more AI credits automatically when the month's and the packs' credits run out, up to the ceiling. */
    @Column(name = "ai_topup_enabled", nullable = false)
    @Getter
    @Setter
    private boolean aiTopupEnabled;

    @Column(name = "ai_topup_ceiling_eur", precision = 10, scale = 2)
    @Getter
    @Setter
    private java.math.BigDecimal aiTopupCeilingEur;

    @Column(name = "plan_changed_at")
    @Getter
    @Setter
    private Instant planChangedAt;

    /** The company's AI spending limit per calendar month in euros; null uses the platform default. */
    @Column(name = "ai_monthly_limit_eur", precision = 10, scale = 2)
    @Getter
    @Setter
    private java.math.BigDecimal aiMonthlyLimitEur;

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL)
    @Getter
    @Setter
    private List<User> users;

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL)
    @Getter
    @Setter
    private List<Project> projects;

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL)
    @Getter
    @Setter
    private List<PriceList> priceLists;
}
