package com.aic.core.finance.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/finance/payments")
public class PaymentController {
    public record CreatePaymentRequest(UUID projectId, UUID opportunityId, @NotBlank @Size(max=120) String provider,
        @NotNull @Positive BigDecimal amount, @NotBlank @Size(min=3,max=8) String currency,
        @NotBlank @Size(max=200) String idempotencyKey) {}
    public record ReceivePaymentRequest(@NotBlank @Size(max=240) String providerReference,
        @NotBlank @Size(max=2000) String evidenceUrl, @NotBlank @Size(min=10,max=2000) String evidenceNote) {}
    private final JdbcTemplate jdbc; private final AuditService audit;
    private final boolean securityEnabled;
    public PaymentController(JdbcTemplate jdbc, AuditService audit,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.audit = audit; this.securityEnabled = securityEnabled;
    }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@Valid @RequestBody CreatePaymentRequest request, Authentication auth) {
        requireOwner(auth);
        if (request.projectId() == null && request.opportunityId() == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Project or opportunity is required");
        if (request.projectId() != null && jdbc.queryForList("SELECT id FROM aic_projects WHERE id=?", request.projectId()).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        if (request.opportunityId() != null && jdbc.queryForList("SELECT id FROM aic_opportunities WHERE id=?", request.opportunityId()).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found");
        UUID id = UUID.randomUUID();
        String requestHash = hash(request.projectId() + "|" + request.opportunityId() + "|" + request.provider().trim() + "|" + request.amount().toPlainString() + "|" + request.currency().toUpperCase());
        int inserted = jdbc.update("INSERT INTO aic_payment_records(id,project_id,opportunity_id,provider,idempotency_key,request_hash,amount,currency,created_by) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT (idempotency_key) DO NOTHING",
            id, request.projectId(), request.opportunityId(), request.provider().trim(), request.idempotencyKey(), requestHash, request.amount(), request.currency().toUpperCase(), auth.getName());
        if (inserted == 0) {
            var existing = jdbc.queryForMap("SELECT * FROM aic_payment_records WHERE idempotency_key=?", request.idempotencyKey());
            if (!requestHash.equals(existing.get("request_hash"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was reused with a different payment request");
            return existing;
        }
        audit.record(auth.getName(), "PAYMENT_EXPECTED_RECORDED", "PAYMENT", id, Map.of("amount", request.amount().toPlainString(), "currency", request.currency().toUpperCase()));
        return jdbc.queryForMap("SELECT * FROM aic_payment_records WHERE id=?", id);
    }

    @GetMapping public Map<String,Object> list(@RequestParam(defaultValue="ALL") String status, Authentication auth) {
        requireOwner(auth);
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_payment_records WHERE (?='ALL' OR status=?) ORDER BY created_at DESC LIMIT 300", status.toUpperCase(), status.toUpperCase()));
    }

    @PostMapping("/{id}/confirm") @Transactional
    public Map<String,Object> confirm(@PathVariable UUID id, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_payment_records WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found");
        if ("CONFIRMED".equals(rows.getFirst().get("status"))) return rows.getFirst();
        if (!"PENDING".equals(rows.getFirst().get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending payments can be confirmed");
        jdbc.update("UPDATE aic_payment_records SET status='CONFIRMED',updated_at=now() WHERE id=?", id);
        audit.record(auth.getName(), "PAYMENT_CONFIRMED", "PAYMENT", id, Map.of("note", "Expected payment confirmed; not yet counted as received income"));
        return jdbc.queryForMap("SELECT * FROM aic_payment_records WHERE id=?", id);
    }

    @PostMapping("/{id}/receive") @Transactional
    public Map<String,Object> receive(@PathVariable UUID id, @Valid @RequestBody ReceivePaymentRequest request, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_payment_records WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found");
        var payment = rows.getFirst();
        if ("RECEIVED".equals(payment.get("status"))) {
            if (request.providerReference().equals(payment.get("provider_reference")) && request.evidenceUrl().equals(payment.get("evidence_url"))) return payment;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment was already recorded with different receipt evidence");
        }
        if (!java.util.Set.of("PENDING","CONFIRMED").contains(String.valueOf(payment.get("status")))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment cannot be marked received from its current state");
        try { URI uri = URI.create(request.evidenceUrl()); if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException(); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Payment evidence must be a valid HTTPS URL"); }
        if (!jdbc.queryForList("SELECT id FROM aic_payment_records WHERE provider=? AND provider_reference=? AND id<>? LIMIT 1",
                payment.get("provider"), request.providerReference(), id).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Provider reference is already linked to another payment");
        UUID incomeId = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_income_records(id,project_id,opportunity_id,source_name,description,amount,currency,status,external_reference,received_at) VALUES (?,?,?,?,?,?,?,'RECEIVED',?,now())", incomeId, payment.get("project_id"), payment.get("opportunity_id"), payment.get("provider"),
            request.evidenceNote(), payment.get("amount"), payment.get("currency"), request.providerReference());
        jdbc.update("UPDATE aic_payment_records SET status='RECEIVED',provider_reference=?,evidence_url=?,evidence_note=?,income_record_id=?,received_at=now(),updated_at=now() WHERE id=?",
            request.providerReference(), request.evidenceUrl(), request.evidenceNote(), incomeId, id);
        audit.record(auth.getName(), "PAYMENT_RECEIVED_RECORDED", "PAYMENT", id, Map.of("incomeRecordId", incomeId.toString(), "providerReference", request.providerReference()));
        return jdbc.queryForMap("SELECT * FROM aic_payment_records WHERE id=?", id);
    }
    private String hash(String value) { try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); } catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); } }
    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
                auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }
}
