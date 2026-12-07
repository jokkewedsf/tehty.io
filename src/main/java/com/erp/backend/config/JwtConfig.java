package com.erp.backend.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Signs and verifies login tokens with one HMAC secret (HS256).
 * Production must set JWT_SECRET (at least 32 characters). Without it, development
 * runs get a random secret, so tokens stop working when the server restarts.
 */
@Configuration
public class JwtConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtConfig.class);
    static final int MIN_SECRET_LENGTH = 32;

    @Bean
    public SecretKey jwtSigningKey(@Value("${app.jwt.secret:}") String secret,
                                   @Value("${app.jwt.require-secret:false}") boolean requireSecret) {
        byte[] bytes;
        if (secret == null || secret.isBlank()) {
            if (requireSecret) {
                throw new IllegalStateException("JWT_SECRET must be set in production");
            }
            log.warn("JWT_SECRET is not set: using a random signing key, tokens reset on restart");
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        } else {
            if (secret.length() < MIN_SECRET_LENGTH) {
                throw new IllegalStateException("JWT_SECRET must be at least " + MIN_SECRET_LENGTH + " characters");
            }
            bytes = secret.getBytes(StandardCharsets.UTF_8);
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
        return NimbusJwtDecoder.withSecretKey(jwtSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
    }
}
