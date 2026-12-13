package com.erp.backend.services;

import com.erp.backend.entities.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Service
public class TokenService {

    public static final String ISSUER = "kentta";
    public static final String TENANT_CLAIM = "tenant";
    public static final String ROLE_CLAIM = "role";
    /** Set on a support login: the id of the platform admin acting as the user. */
    public static final String IMPERSONATOR_CLAIM = "imp";
    public static final Duration IMPERSONATION_LIFETIME = Duration.ofMinutes(30);

    private final JwtEncoder encoder;
    private final Duration lifetime;

    public TokenService(JwtEncoder encoder, @Value("${app.jwt.lifetime-hours:12}") long lifetimeHours) {
        this.encoder = encoder;
        this.lifetime = Duration.ofHours(lifetimeHours);
    }

    public IssuedToken issue(User user) {
        return issue(user, null, lifetime);
    }

    /** A short support login as {@code user} by a platform admin; everything done with it is audited. */
    public IssuedToken issueImpersonation(User user, User admin) {
        return issue(user, admin, IMPERSONATION_LIFETIME);
    }

    private IssuedToken issue(User user, User impersonator, Duration validFor) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(validFor);
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(String.valueOf(user.getId()))
            .issuedAt(now)
            .expiresAt(expiresAt)
            .claim(TENANT_CLAIM, user.getTenant().getId())
            .claim(ROLE_CLAIM, user.getRole().name());
        if (impersonator != null) builder.claim(IMPERSONATOR_CLAIM, impersonator.getId());
        JwtClaimsSet claims = builder.build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }

    public record IssuedToken(String value, Instant expiresAt) {
    }
}
