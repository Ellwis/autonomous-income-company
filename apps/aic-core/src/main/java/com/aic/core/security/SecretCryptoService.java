package com.aic.core.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class SecretCryptoService {
    private static final String LOCAL_FALLBACK = "AIC_LOCAL_ONLY_ENCRYPTION_KEY_CHANGE_BEFORE_PRODUCTION_2026";
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public SecretCryptoService(
            @Value("${aic.encryption-key:}") String configuredKey,
            @Value("${aic.environment:local}") String environment) {
        String material = configuredKey == null || configuredKey.isBlank() ? "" : configuredKey;
        if (material.length() < 32) {
            if ("production".equalsIgnoreCase(environment)) {
                throw new IllegalStateException("AIC_ENCRYPTION_KEY must be configured with at least 32 characters in production");
            }
            material = LOCAL_FALLBACK;
        }
        try {
            this.key = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to initialize the secret encryption key", ex);
        }
    }

    public String encrypt(String plaintext) {
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, combined, 0, nonce.length);
            System.arraycopy(encrypted, 0, combined, nonce.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to encrypt AIC secret", ex);
        }
    }

    public String decrypt(String ciphertext) {
        try {
            byte[] combined = Base64.getDecoder().decode(ciphertext);
            if (combined.length < 29) throw new IllegalArgumentException("Invalid encrypted secret");
            byte[] nonce = java.util.Arrays.copyOfRange(combined, 0, 12);
            byte[] encrypted = java.util.Arrays.copyOfRange(combined, 12, combined.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to decrypt AIC secret; check AIC_ENCRYPTION_KEY", ex);
        }
    }
}
