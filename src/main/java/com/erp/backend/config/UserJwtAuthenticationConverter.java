package com.erp.backend.config;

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

    public UserJwtAuthenticationConverter(UserRepository userRepository) {
        this.userRepository = userRepository;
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
        if (!user.isEnabled() || tenantClaim == null
            || !Objects.equals(String.valueOf(tenantClaim), String.valueOf(user.getTenant().getId()))) {
            throw invalid();
        }
        return new UsernamePasswordAuthenticationToken(user, jwt, user.getAuthorities());
    }

    private static OAuth2AuthenticationException invalid() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token", "Kirjautuminen vanheni", null));
    }
}
