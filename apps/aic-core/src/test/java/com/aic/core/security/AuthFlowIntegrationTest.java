package com.aic.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.security.enabled=true",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.session-cookie-secure=false",
    "aic.mfa-required=true",
    "aic.encryption-key=this-is-a-test-encryption-key-with-more-than-32-characters"
})
@AutoConfigureMockMvc
@Transactional
class AuthFlowIntegrationTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TotpService totp;
    @Autowired private SecretCryptoService crypto;

    @Test
    void firstOwnerSetupEncryptsTotpAndLoginRequiresAuthenticatorCode() throws Exception {
        String email = "owner-" + java.util.UUID.randomUUID() + "@aic.test";
        String password = "Strong-owner-password-2026!";

        MvcResult setup = mockMvc.perform(post("/api/v1/auth/setup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(java.util.Map.of("email", email, "password", password))))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode setupBody = mapper.readTree(setup.getResponse().getContentAsString());
        String secret = setupBody.get("mfaSecret").asText();
        assertThat(secret).isNotBlank();

        String encryptedSecret = jdbc.queryForObject(
            "SELECT totp_secret FROM aic_users WHERE email=?", String.class, email);
        assertThat(encryptedSecret).isNotEqualTo(secret);
        assertThat(crypto.decrypt(encryptedSecret)).isEqualTo(secret);

        String code = totp.codeAt(secret, java.time.Instant.now());
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(java.util.Map.of(
                    "email", email, "password", password, "totpCode", code))))
            .andExpect(status().isOk())
            .andReturn();

        String setCookie = login.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("AIC_SESSION=").contains("HttpOnly").contains("SameSite=Strict");

        String cookieValue = setCookie.split(";", 2)[0].substring("AIC_SESSION=".length());
        mockMvc.perform(get("/api/v1/auth/me").cookie(new Cookie("AIC_SESSION", cookieValue)))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/setup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(java.util.Map.of("email", "second@aic.test", "password", password))))
            .andExpect(status().isConflict());
    }

    @Test
    void loginWithoutValidTotpCodeIsRejected() throws Exception {
        String email = "mfa-" + java.util.UUID.randomUUID() + "@aic.test";
        String password = "Strong-owner-password-2026!";
        mockMvc.perform(post("/api/v1/auth/setup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(java.util.Map.of("email", email, "password", password))))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(java.util.Map.of(
                    "email", email, "password", password, "totpCode", "abc123"))))
            .andExpect(status().isUnauthorized());
    }
}
