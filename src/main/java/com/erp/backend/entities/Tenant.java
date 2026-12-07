package com.erp.backend.entities;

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
