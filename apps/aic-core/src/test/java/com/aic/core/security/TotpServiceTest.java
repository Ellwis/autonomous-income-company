package com.aic.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpServiceTest {
    private final TotpService service = new TotpService();

    @Test
    void generatedSecretProducesSixDigitCodeThatValidates() {
        String secret = service.generateSecret();
        String code = service.codeAt(secret, Instant.now());
        assertThat(secret).hasSizeGreaterThan(20);
        assertThat(code).matches("\\d{6}");
        assertThat(service.verify(secret, code)).isTrue();
    }

    @Test
    void rejectsMalformedCodesAndSecrets() {
        String secret = service.generateSecret();
        assertThat(service.verify(secret, "123")).isFalse();
        assertThat(service.verify("not-base32!", "123456")).isFalse();
    }
}
