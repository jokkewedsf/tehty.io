package com.erp.backend.services;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Encrypts secrets stored in the database, such as a company's integration credentials, with
 * AES-256-GCM. The key is derived from APP_SECRET_KEY. Each value is bound to its company: a value
 * copied to another company's row does not decrypt.
 *
 * <p>Stored form: {@code v1:} + Base64(12-byte nonce + ciphertext and tag). Changing APP_SECRET_KEY
 * makes stored secrets unreadable, so they would have to be entered again.
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
    private static final String PREFIX = "v1:";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public SecretCipher(@Value("${app.secret-key:}") String secretKey,
                        @Value("${app.require-secret-key:false}") boolean required) {
        if (secretKey == null || secretKey.isBlank()) {
            if (required) {
                throw new IllegalStateException("APP_SECRET_KEY must be set (at least 32 random characters)");
            }
            log.warn("APP_SECRET_KEY is not set; using a temporary key. Encrypted secrets will not survive a restart.");
            byte[] temporary = new byte[32];
            random.nextBytes(temporary);
            this.key = new SecretKeySpec(temporary, "AES");
        } else {
            if (secretKey.length() < 32) {
                throw new IllegalStateException("APP_SECRET_KEY must be at least 32 characters");
            }
            this.key = new SecretKeySpec(sha256(secretKey), "AES");
        }
    }

    public String encrypt(String plaintext, long tenantId) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(context(tenantId));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + sealed.length)
                .put(nonce).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not encrypt secret", e);
        }
    }

    public String decrypt(String stored, long tenantId) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Not an encrypted secret");
        }
        try {
            byte[] data = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, NONCE_BYTES));
            cipher.updateAAD(context(tenantId));
            return new String(cipher.doFinal(data, NONCE_BYTES, data.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Secret could not be decrypted (wrong company, changed key or damaged value)", e);
        }
    }

    private static byte[] context(long tenantId) {
        return ("tenant:" + tenantId).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
