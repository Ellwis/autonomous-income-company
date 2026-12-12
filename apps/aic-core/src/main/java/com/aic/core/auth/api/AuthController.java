package com.aic.core.auth.api;

import com.aic.core.security.JwtService;
import com.aic.core.security.SecretCryptoService;
import com.aic.core.security.TotpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password, String totpCode) {}
    public record SetupRequest(@Email @NotBlank String email, @Size(min = 14, max = 200) String password) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @Size(min = 14, max = 200) String newPassword) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TotpService totpService;
    private final SecretCryptoService secretCrypto;
    private final boolean secureCookie;
    private final boolean mfaRequired;
    private final boolean securityEnabled;

    public AuthController(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, JwtService jwtService,
            TotpService totpService, SecretCryptoService secretCrypto,
            @Value("${aic.session-cookie-secure:false}") boolean secureCookie,
            @Value("${aic.mfa-required:true}") boolean mfaRequired,
            @Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.passwordEncoder = passwordEncoder; this.jwtService = jwtService;
        this.totpService = totpService; this.secretCrypto = secretCrypto;
        this.secureCookie = secureCookie; this.mfaRequired = mfaRequired; this.securityEnabled = securityEnabled;
    }

    @GetMapping("/status")
    public Map<String,Object> status() {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM aic_users", Integer.class);
        return Map.of("setupRequired", count == null || count == 0, "mfaRequired", mfaRequired, "authenticationEnabled", securityEnabled);
    }

    @PostMapping("/setup")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> setup(@Valid @RequestBody SetupRequest request) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(9173001)", Object.class);
        Integer count = jdbc.queryForObject("SELECT count(*) FROM aic_users", Integer.class);
        if (count != null && count > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Owner setup has already been completed");
        String email = request.email().trim().toLowerCase();
        String totpSecret = totpService.generateSecret();
        UUID id = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_users(id,email,password_hash,role,enabled,must_change_password,totp_secret,mfa_enabled)
            VALUES (?,?,?,'OWNER',TRUE,FALSE,?,TRUE)
            """, id, email, passwordEncoder.encode(request.password()), secretCrypto.encrypt(totpSecret));
        return Map.of("email", email, "role", "OWNER", "setupCompleted", true,
            "mfaRequired", true, "mfaSecret", totpSecret, "otpAuthUri", totpService.otpAuthUri(email, totpSecret),
            "notice", "Add this secret to your authenticator app. The secret is shown only once. Then sign in using the current 6-digit code.");
    }

    @PostMapping("/login")
    public Map<String,Object> login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest,
                                    HttpServletResponse response) {
        String email = request.email().trim().toLowerCase();
        String ip = servletRequest.getRemoteAddr() == null ? "unknown" : servletRequest.getRemoteAddr();
        Integer recentFailures = jdbc.queryForObject("""
            SELECT count(*) FROM aic_login_attempts
            WHERE attempted_at > now() - interval '15 minutes'
              AND succeeded = FALSE AND (remote_ip=? OR email=?)
            """, Integer.class, ip, email);
        if (recentFailures != null && recentFailures >= 10)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many failed sign-in attempts. Try again in 15 minutes.");

        var users = jdbc.query("""
            SELECT email,password_hash,enabled,must_change_password,totp_secret,mfa_enabled
            FROM aic_users WHERE email=?
            """, (rs, row) -> Map.of(
                "email", rs.getString("email"), "passwordHash", rs.getString("password_hash"),
                "enabled", rs.getBoolean("enabled"), "mustChangePassword", rs.getBoolean("must_change_password"),
                "totpSecret", rs.getString("totp_secret") == null ? "" : rs.getString("totp_secret"),
                "mfaEnabled", rs.getBoolean("mfa_enabled")
            ), email);

        if (users.isEmpty() || !Boolean.TRUE.equals(users.getFirst().get("enabled")) ||
                !passwordEncoder.matches(request.password(), (String) users.getFirst().get("passwordHash"))) {
            jdbc.update("INSERT INTO aic_login_attempts(email,remote_ip,succeeded) VALUES (?,?,FALSE)", email, ip);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        boolean mfaEnabled = Boolean.TRUE.equals(users.getFirst().get("mfaEnabled"));
        String encryptedTotpSecret = (String) users.getFirst().get("totpSecret");
        String plainTotpSecret = encryptedTotpSecret.isBlank() ? "" : secretCrypto.decrypt(encryptedTotpSecret);
        if ((mfaRequired || mfaEnabled) && (!mfaEnabled || !totpService.verify(plainTotpSecret, request.totpCode()))) {
            jdbc.update("INSERT INTO aic_login_attempts(email,remote_ip,succeeded) VALUES (?,?,FALSE)", email, ip);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid 6-digit authenticator code is required");
        }

        jdbc.update("INSERT INTO aic_login_attempts(email,remote_ip,succeeded) VALUES (?,?,TRUE)", email, ip);
        issueCookie(email, response);
        return Map.of("email", email, "role", "OWNER",
            "mustChangePassword", users.getFirst().get("mustChangePassword"), "mfaEnabled", mfaEnabled,
            "expiresInSeconds", 43200);
    }

    private void issueCookie(String email, HttpServletResponse response) {
        String token = jwtService.issue(email, 60 * 60 * 12);
        var cookie = org.springframework.http.ResponseCookie.from("AIC_SESSION", token)
            .httpOnly(true).secure(secureCookie).sameSite("Strict").path("/").maxAge(Duration.ofHours(12)).build();
        response.addHeader("Set-Cookie", cookie.toString());
    }

    @PostMapping("/logout")
    public Map<String,String> logout(HttpServletResponse response) {
        var cookie = org.springframework.http.ResponseCookie.from("AIC_SESSION", "")
            .httpOnly(true).secure(secureCookie).sameSite("Strict").path("/").maxAge(Duration.ZERO).build();
        response.addHeader("Set-Cookie", cookie.toString());
        return Map.of("status", "logged_out");
    }

    @GetMapping("/me")
    public Map<String,Object> me(Authentication authentication) {
        return jdbc.queryForMap("SELECT email, role, must_change_password AS \"mustChangePassword\", mfa_enabled AS \"mfaEnabled\" FROM aic_users WHERE email = ?",
            authentication.getName());
    }

    @PostMapping("/change-password")
    public Map<String,String> changePassword(@Valid @RequestBody ChangePasswordRequest request, Authentication authentication) {
        var rows = jdbc.query("SELECT password_hash FROM aic_users WHERE email = ?", (rs, row) -> rs.getString(1), authentication.getName());
        if (rows.isEmpty() || !passwordEncoder.matches(request.currentPassword(), rows.getFirst()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
        jdbc.update("UPDATE aic_users SET password_hash=?, must_change_password=FALSE, updated_at=now() WHERE email=?",
            passwordEncoder.encode(request.newPassword()), authentication.getName());
        return Map.of("status", "password_changed");
    }
}
