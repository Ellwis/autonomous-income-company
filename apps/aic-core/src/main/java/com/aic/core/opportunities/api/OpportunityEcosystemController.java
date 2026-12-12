package com.aic.core.opportunities.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
@RequestMapping("/api/v1")
public class OpportunityEcosystemController {
    public record SourcePolicyRequest(boolean enabled, @NotBlank String termsDecision, @NotBlank @Size(min=10,max=2000) String note) {}
    public record EvidenceRequest(@NotBlank String evidenceType, @NotBlank @Size(max=160) String sourceName,
        @NotBlank @Size(max=2000) String sourceUrl, @NotBlank @Size(min=10,max=12000) String excerpt) {}
    public record EvidenceDecisionRequest(boolean verified, @NotBlank @Size(min=10,max=2000) String note) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final boolean securityEnabled;
    public OpportunityEcosystemController(JdbcTemplate jdbc, AuditService audit,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.audit = audit; this.securityEnabled = securityEnabled;
    }

    @GetMapping("/opportunity-sources")
    public Map<String,Object> sources(Authentication auth) { requireOwner(auth); return Map.of("data", jdbc.queryForList("SELECT * FROM aic_opportunity_sources ORDER BY source_key")); }

    @PutMapping("/opportunity-sources/{sourceKey}/policy")
    @Transactional
    public Map<String,Object> updateSourcePolicy(@PathVariable String sourceKey, @Valid @RequestBody SourcePolicyRequest request, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_opportunity_sources WHERE source_key=? FOR UPDATE", sourceKey.toUpperCase());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity source not found");
        String decision = request.termsDecision().toUpperCase();
        if (!java.util.Set.of("PENDING","APPROVED","REJECTED").contains(decision))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid terms decision");
        boolean enabled = request.enabled() && "APPROVED".equals(decision);
        jdbc.update("UPDATE aic_opportunity_sources SET enabled=?,terms_review_status=?,terms_reviewed_at=CASE WHEN ?='PENDING' THEN NULL ELSE now() END, terms_reviewed_by=?,updated_at=now() WHERE source_key=?", enabled, decision, decision, auth.getName(), sourceKey.toUpperCase());
        audit.record(auth.getName(), "OPPORTUNITY_SOURCE_POLICY_UPDATED", "OPPORTUNITY_SOURCE", null,
            Map.of("sourceKey", sourceKey.toUpperCase(), "enabled", enabled, "termsDecision", decision, "note", request.note() == null ? "" : request.note()));
        return jdbc.queryForMap("SELECT * FROM aic_opportunity_sources WHERE source_key=?", sourceKey.toUpperCase());
    }

    @PostMapping("/opportunities/{id}/evidence")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addEvidence(@PathVariable UUID id, @Valid @RequestBody EvidenceRequest request, Authentication auth) {
        requireOwner(auth);
        requireOpportunity(id);
        String type = request.evidenceType().toUpperCase();
        if (!java.util.Set.of("OFFICIAL_TERMS","PAYOUT_PROOF","ELIGIBILITY","CLIENT_IDENTITY","SCOPE","OTHER").contains(type))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid evidence type");
        try {
            URI uri = URI.create(request.sourceUrl().trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Evidence URL must be a valid HTTPS URL"); }
        UUID evidenceId = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_opportunity_evidence(id,opportunity_id,evidence_type,source_name,source_url,excerpt) VALUES (?,?,?,?,?,?)", evidenceId, id, type, request.sourceName().trim(), request.sourceUrl().trim(), request.excerpt().trim());
        audit.record(auth.getName(), "OPPORTUNITY_EVIDENCE_ADDED", "OPPORTUNITY_EVIDENCE", evidenceId, Map.of("opportunityId", id.toString(), "type", type));
        return jdbc.queryForMap("SELECT * FROM aic_opportunity_evidence WHERE id=?", evidenceId);
    }

    @GetMapping("/opportunities/{id}/evidence")
    public Map<String,Object> evidence(@PathVariable UUID id, Authentication auth) { requireOwner(auth); requireOpportunity(id); return Map.of("data", jdbc.queryForList("SELECT * FROM aic_opportunity_evidence WHERE opportunity_id=? ORDER BY created_at DESC", id)); }

    @PostMapping("/opportunity-evidence/{evidenceId}/decision")
    @Transactional
    public Map<String,Object> decideEvidence(@PathVariable UUID evidenceId, @Valid @RequestBody EvidenceDecisionRequest request, Authentication auth) {
        requireOwner(auth);
        var rows = jdbc.queryForList("SELECT * FROM aic_opportunity_evidence WHERE id=? FOR UPDATE", evidenceId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found");
        String status = request.verified() ? "VERIFIED" : "REJECTED";
        jdbc.update("UPDATE aic_opportunity_evidence SET verification_status=?,verification_note=?,verified_by=?,verified_at=now() WHERE id=?",
            status, request.note(), auth.getName(), evidenceId);
        audit.record(auth.getName(), "OPPORTUNITY_EVIDENCE_" + status, "OPPORTUNITY_EVIDENCE", evidenceId, Map.of());
        return jdbc.queryForMap("SELECT * FROM aic_opportunity_evidence WHERE id=?", evidenceId);
    }

    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
                auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }

    private void requireOpportunity(UUID id) {
        if (jdbc.queryForList("SELECT id FROM aic_opportunities WHERE id=?", id).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found");
    }
}
