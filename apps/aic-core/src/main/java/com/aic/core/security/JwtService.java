package com.aic.core.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {
    private final byte[] secret;

    public JwtService(@Value("${aic.session-secret:}") String configuredSecret,
                      @Value("${aic.environment:local}") String environment) {
        if (configuredSecret == null || configuredSecret.length() < 32) {
            if ("production".equalsIgnoreCase(environment)) {
                throw new IllegalStateException("AIC_SESSION_SECRET must contain at least 32 characters in production");
            }
            this.secret = "AIC_LOCAL_DEVELOPMENT_ONLY_SECRET_CHANGE_BEFORE_DEPLOY_2026".getBytes(StandardCharsets.UTF_8);
        } else {
            this.secret = configuredSecret.getBytes(StandardCharsets.UTF_8);
        }
    }

    public String issue(String subject, long ttlSeconds) {
        long expiresAt = Instant.now().getEpochSecond() + ttlSeconds;
        String payload = subject + "|" + expiresAt;
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(encoded));
    }

    public String validateAndGetSubject(String token) {
        try {
            String[] parts = token.split("\\.", 2);
            if (parts.length != 2) return null;
            byte[] expected = sign(parts[0]);
            byte[] actual = Base64.getUrlDecoder().decode(parts[1]);
            if (!MessageDigest.isEqual(expected, actual)) return null;
            String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            int separator = payload.lastIndexOf('|');
            if (separator <= 0) return null;
            String subject = payload.substring(0, separator);
            long expiresAt = Long.parseLong(payload.substring(separator + 1));
            return expiresAt > Instant.now().getEpochSecond() ? subject : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private byte[] sign(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to sign AIC session token", ex);
        }
    }
}
