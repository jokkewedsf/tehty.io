package com.erp.backend.entities;

import com.erp.backend.enums.Role;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

@Entity
@Table(name = "users")
@NoArgsConstructor
public class User implements UserDetails {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Getter
    private Long id;

    @Column(nullable = false)
    @Getter
    @Setter
    private String firstName;

    @Column(nullable = false)
    @Getter
    @Setter
    private String lastName;

    @Column(nullable = false, unique = true)
    @Getter
    @Setter
    private String email;

    @Column(nullable = false)
    @Setter
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Getter
    @Setter
    private Role role;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    @Getter
    @Setter
    private Tenant tenant;

    @Column(nullable = false)
    @Getter
    @Setter
    private boolean active = true;

    @Getter
    @Setter
    private java.time.Instant lastLoginAt;

    /**
     * A request made with an API key: acts in the key creator's company with the key's own role
     * (office or read-only), never saved. The id is the creator's, so changes are attributed to them.
     */
    @jakarta.persistence.Transient
    private boolean viaApiKey;

    /** True for a request signed in with an API key rather than a person's login. */
    public boolean isViaApiKey() {
        return viaApiKey;
    }

    public static User apiPrincipal(User creator, Role role, String keyName) {
        User user = new User();
        user.id = creator.getId();
        user.firstName = "API";
        user.lastName = keyName;
        user.email = creator.getEmail();
        user.password = "";
        user.role = role;
        user.tenant = creator.getTenant();
        user.active = true;
        user.viaApiKey = true;
        return user;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }
}
