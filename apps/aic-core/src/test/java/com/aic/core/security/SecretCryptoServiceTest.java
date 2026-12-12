package com.aic.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;

class SecretCryptoServiceTest {
    @Test
    void encryptsAndDecryptsSecretWithAuthenticatedEncryption() {
        SecretCryptoService crypto = new SecretCryptoService("this-is-a-test-key-with-more-than-32-characters", "test");
        String encrypted = crypto.encrypt("JBSWY3DPEHPK3PXP");
        assertThat(encrypted).isNotEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(crypto.decrypt(encrypted)).isEqualTo("JBSWY3DPEHPK3PXP");
    }

    @Test
    void rejectsTamperedCiphertext() {
        SecretCryptoService crypto = new SecretCryptoService("this-is-a-test-key-with-more-than-32-characters", "test");
        String encrypted = crypto.encrypt("secret-value");
        String tampered = encrypted.substring(0, encrypted.length() - 3) + "AAA";
        assertThatThrownBy(() -> crypto.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }
}
