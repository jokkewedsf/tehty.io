package com.erp.backend.config;

import java.util.ArrayList;
import java.util.List;

import com.erp.backend.platform.Impersonation;
import com.erp.backend.platform.PlatformAdmins;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import com.erp.backend.tenancy.TenantScope;
import com.erp.backend.entities.User;
import com.erp.backend.repositories.UserRepository;
import com.erp.backend.services.TokenService;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Turns a verified token into the logged-in {@link User}. The user is loaded on every
 * request, so a deactivated user or a changed role takes effect immediately.
 */
@Component
public class UserJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final UserRepository userRepository;
    private final PlatformAdmins platformAdmins;

    public UserJwtAuthenticationConverter(UserRepository userRepository, PlatformAdmins platformAdmins) {
        this.userRepository = userRepository;
        this.platformAdmins = platformAdmins;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        if (!TokenService.ISSUER.equals(jwt.getClaimAsString("iss"))) {
            throw invalid();
        }
        Long userId;
        try {
            userId = Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw invalid();
        }
        // The company is not known until the user is loaded, so this one lookup looks across companies.
        User user = TenantScope.asSystem(() -> userRepository.findWithTenantById(userId))
            .orElseThrow(UserJwtAuthenticationConverter::invalid);
        Object tenantClaim = jwt.getClaims().get(TokenService.TENANT_CLAIM);
        // A suspended or deleted company's logins stop working at once.
        if (!user.isEnabled() || !user.getTenant().isActive() || tenantClaim == null
            || !Objects.equals(String.valueOf(tenantClaim), String.valueOf(user.getTenant().getId()))) {
            throw invalid();
        }
        Object impersonatorClaim = jwt.getClaims().get(TokenService.IMPERSONATOR_CLAIM);
        if (impersonatorClaim != null) {
            // A support login: valid only while the admin is still a platform admin. It never carries
            // platform rights itself, only the user's own role.
            User admin = TenantScope.asSystem(() -> userRepository.findWithTenantById(Long.valueOf(String.valueOf(impersonatorClaim))))
                .filter(platformAdmins::isPlatformAdmin)
                .orElseThrow(UserJwtAuthenticationConverter::invalid);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(user, jwt, user.getAuthorities());
            authentication.setDetails(new Impersonation(admin.getId(), admin.getEmail()));
            return authentication;
        }
        List<GrantedAuthority> authorities = new ArrayList<>(user.getAuthorities());
        if (platformAdmins.isPlatformAdmin(user)) authorities.add(new SimpleGrantedAuthority(PlatformAdmins.ROLE));
        return new UsernamePasswordAuthenticationToken(user, jwt, authorities);
    }

    private static OAuth2AuthenticationException invalid() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token", "Kirjautuminen vanheni", null));
    }
}
