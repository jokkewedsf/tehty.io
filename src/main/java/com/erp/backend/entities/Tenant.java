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
