package com.aic.core.opportunities.api;

import com.aic.core.system.application.AuditService;
import com.aic.core.agents.application.AgentRuntimeClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/opportunities")
public class OpportunityResearchController {
    public record ResearchRequest(
        @NotBlank @Size(max=160) String platformName,
        @Size(max=2000) String officialTermsUrl,
        @Size(max=2000) String payoutEvidenceUrl,
        @Size(max=120) String paymentMethod,
        @Size(max=8) String countryCode,
        boolean countryEligible,
        boolean termsReviewed,
        @Size(max=40) String automationPolicy,
        @PositiveOrZero BigDecimal capitalRequired,
        @Min(0) @Max(100) Integer riskScore,
        @NotBlank @Size(min=10,max=12000) String notes
    ) {}

    public record VerificationRequest(
        boolean independentPaymentEvidence,
        boolean eligibilityConfirmed,
        boolean termsReviewed,
        boolean capitalFree,
        @Min(0) @Max(100) Integer riskScore,
        @NotBlank @Size(min=10,max=4000) String reason
    ) {}

    public record TestRequest(
        @NotBlank @Size(max=80) String testType,
        boolean passed,
        @NotBlank @Size(min=10,max=8000) String notes,
        @PositiveOrZero BigDecimal actualCost,
        @PositiveOrZero BigDecimal actualHours
    ) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final AgentRuntimeClient runtime;
    private final boolean securityEnabled;

    public OpportunityResearchController(JdbcTemplate jdbc, AuditService audit, AgentRuntimeClient runtime,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.audit = audit; this.runtime = runtime; this.securityEnabled = securityEnabled;
    }

    @PostMapping("/{id}/research")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> research(@PathVariable UUID id, @Valid @RequestBody ResearchRequest request,
                                       Authentication auth) {
        requireOwner(auth);
        requireOpportunity(id);
        String policy = request.automationPolicy() == null ? "MANUAL_ONLY" : request.automationPolicy().toUpperCase();
        if (!java.util.Set.of("MANUAL_ONLY","API_ALLOWED","BROWSER_ALLOWED","PROHIBITED").contains(policy))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid automation policy");
        int risk = request.riskScore() == null ? 50 : request.riskScore();
        UUID reportId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_research_reports(id,opportunity_id,platform_name,official_terms_url,payout_evidence_url,
                payment_method,country_code,country_eligible,terms_reviewed,automation_policy,capital_required,
                risk_score,notes,researched_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, reportId, id, request.platformName(), request.officialTermsUrl(), request.payoutEvidenceUrl(),
            request.paymentMethod(), request.countryCode() == null ? null : request.countryCode().toUpperCase(),
            request.countryEligible(), request.termsReviewed(), policy,
            request.capitalRequired() == null ? BigDecimal.ZERO : request.capitalRequired(),
            risk, request.notes(), auth.getName());
        jdbc.update("UPDATE aic_opportunities SET status='RESEARCHED', risk_score=?, updated_at=now() WHERE id=?", risk, id);
        audit.record(auth.getName(), "OPPORTUNITY_RESEARCH_RECORDED", "OPPORTUNITY", id,
            Map.of("researchReportId", reportId.toString(), "riskScore", risk, "automationPolicy", policy));
        return jdbc.queryForMap("SELECT * FROM aic_research_reports WHERE id=?", reportId);
    }

    @PostMapping("/{id}/verify")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> verify(@PathVariable UUID id, @Valid @RequestBody VerificationRequest request,
                                     Authentication auth) {
        requireOwner(auth);
        requireOpportunity(id);
        var reports = jdbc.queryForList("""
            SELECT * FROM aic_research_reports WHERE opportunity_id=? ORDER BY created_at DESC LIMIT 1
            """, id);
        if (reports.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Record a research report before verification");
        Map<String,Object> report = reports.getFirst();
        int risk = request.riskScore() == null ? ((Number) report.get("risk_score")).intValue() : request.riskScore();
        boolean countryEligible = Boolean.TRUE.equals(report.get("country_eligible"));
        boolean termsReviewed = Boolean.TRUE.equals(report.get("terms_reviewed")) && request.termsReviewed();
        boolean officialTermsUrlPresent = report.get("official_terms_url") != null &&
            !String.valueOf(report.get("official_terms_url")).isBlank();
        boolean evidenceUrlPresent = report.get("payout_evidence_url") != null &&
            !String.valueOf(report.get("payout_evidence_url")).isBlank();
        BigDecimal capitalRequired = report.get("capital_required") instanceof BigDecimal amount
            ? amount : new BigDecimal(String.valueOf(report.get("capital_required")));
        boolean capitalIsZero = capitalRequired.signum() == 0;
        int verifiedTermsEvidence = jdbc.queryForObject("SELECT count(*) FROM aic_opportunity_evidence WHERE opportunity_id=? AND evidence_type='OFFICIAL_TERMS' AND verification_status='VERIFIED'", Integer.class, id);
        int verifiedPayoutEvidence = jdbc.queryForObject("SELECT count(*) FROM aic_opportunity_evidence WHERE opportunity_id=? AND evidence_type='PAYOUT_PROOF' AND verification_status='VERIFIED'", Integer.class, id);
        int verifiedEligibilityEvidence = jdbc.queryForObject("SELECT count(*) FROM aic_opportunity_evidence WHERE opportunity_id=? AND evidence_type='ELIGIBILITY' AND verification_status='VERIFIED'", Integer.class, id);
        boolean passed = request.independentPaymentEvidence() && evidenceUrlPresent && verifiedPayoutEvidence > 0 &&
            officialTermsUrlPresent && verifiedTermsEvidence > 0 && request.eligibilityConfirmed() && countryEligible &&
            verifiedEligibilityEvidence > 0 && termsReviewed && request.capitalFree() && capitalIsZero && risk <= 40 &&
            !"PROHIBITED".equals(String.valueOf(report.get("automation_policy")));
        String result = passed ? "VERIFIED" : "REJECTED";
        UUID verificationId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_verifications(id,opportunity_id,research_report_id,result,risk_score,
                independent_payment_evidence,eligibility_confirmed,terms_reviewed,capital_free,reason,verified_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            """, verificationId, id, report.get("id"), result, risk,
            request.independentPaymentEvidence(), request.eligibilityConfirmed(), request.termsReviewed(),
            request.capitalFree(), request.reason(), auth.getName());
        jdbc.update("UPDATE aic_opportunities SET status=?, risk_score=?, updated_at=now() WHERE id=?",
            result, risk, id);
        audit.record(auth.getName(), "OPPORTUNITY_" + result, "OPPORTUNITY", id,
            Map.of("verificationId", verificationId.toString(), "riskScore", risk));
        var stored = jdbc.queryForMap("SELECT * FROM aic_verifications WHERE id=?", verificationId);
        stored.put("decisionPassed", passed);
        stored.put("decisionRules", Map.of(
            "independentPaymentEvidence", request.independentPaymentEvidence() && evidenceUrlPresent && verifiedPayoutEvidence > 0,
            "countryEligibility", request.eligibilityConfirmed() && countryEligible && verifiedEligibilityEvidence > 0,
            "officialTermsUrlPresent", officialTermsUrlPresent && verifiedTermsEvidence > 0,
            "verifiedPayoutEvidence", verifiedPayoutEvidence > 0,
            "verifiedEligibilityEvidence", verifiedEligibilityEvidence > 0,
            "termsReviewed", termsReviewed,
            "capitalFree", request.capitalFree() && capitalIsZero,
            "riskAtMost40", risk <= 40
        ));
        return stored;
    }

    @PostMapping("/{id}/test")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> test(@PathVariable UUID id, @Valid @RequestBody TestRequest request,
                                   Authentication auth) {
        requireOwner(auth);
        Map<String,Object> opportunity = requireOpportunity(id);
        if (!"VERIFIED".equals(opportunity.get("status")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Opportunity must pass verification before testing");
        String testType = request.testType().toUpperCase();
        if (!java.util.Set.of("SCOPE_REVIEW","SANDBOX_POC","DRY_RUN","PAYMENT_FLOW_REVIEW").contains(testType))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid test type");
        UUID testId = UUID.randomUUID();
        String status = request.passed() ? "PASSED" : "FAILED";
        jdbc.update("""
            INSERT INTO aic_opportunity_tests(id,opportunity_id,test_type,status,passed,test_notes,actual_cost,actual_hours,tested_by)
            VALUES (?,?,?,?,?,?,?,?,?)
            """, testId, id, testType, status, request.passed(), request.notes(),
            request.actualCost() == null ? BigDecimal.ZERO : request.actualCost(),
            request.actualHours() == null ? BigDecimal.ZERO : request.actualHours(), auth.getName());
        jdbc.update("UPDATE aic_opportunities SET status=?, updated_at=now() WHERE id=?",
            request.passed() ? "TESTED" : "FAILED", id);
        audit.record(auth.getName(), "OPPORTUNITY_TEST_" + status, "OPPORTUNITY", id,
            Map.of("testId", testId.toString(), "testType", testType));
        return jdbc.queryForMap("SELECT * FROM aic_opportunity_tests WHERE id=?", testId);
    }


    @PostMapping("/{id}/research/auto")
    @Transactional
    public Map<String,Object> autoResearch(@PathVariable UUID id, Authentication auth) {
        requireOwner(auth);
        Map<String,Object> opportunity = requireOpportunity(id);
        Map<String,Object> request = new java.util.LinkedHashMap<>();
        request.put("opportunityId", id.toString());
        request.put("title", opportunity.get("title"));
        Object company = opportunity.get("source_company");
        if (company == null) company = opportunity.get("company");
        if (company == null) company = opportunity.get("source_name");
        request.put("company", company == null ? "" : String.valueOf(company));
        request.put("description", opportunity.get("description") == null ? "" : opportunity.get("description"));
        request.put("sourceName", opportunity.get("source_name") == null ? "" : opportunity.get("source_name"));
        request.put("sourceUrl", opportunity.get("source_url") == null ? "" : opportunity.get("source_url"));
        request.put("countryCode", "IR");
        Map<String,Object> result;
        try { result = runtime.researchOpportunity(request); }
        catch (org.springframework.web.client.RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 503)
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Configure TAVILY_API_KEY in Agent Runtime to enable independent research");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Independent research provider failed: HTTP " + ex.getStatusCode().value());
        }
        var findings = result.get("findings") instanceof java.util.List<?> list ? list : java.util.List.of();
        UUID runId = UUID.randomUUID();
        String status = String.valueOf(result.getOrDefault("status", "PARTIAL"));
        jdbc.update("INSERT INTO aic_research_runs(id,opportunity_id,status,provider,query_text,sources_json,findings_json,completed_at) VALUES (?,?,?,'TAVILY',?,?::jsonb,?::jsonb,now())",
            runId, id, status, result.getOrDefault("query", ""), json(findings), json(result));
        int evidenceAdded = 0;
        for (Object value : findings) {
            if (!(value instanceof Map<?,?> finding)) continue;
            String url = String.valueOf(finding.get("url"));
            String title = String.valueOf(finding.get("title") == null ? "Research result" : finding.get("title"));
            String excerpt = String.valueOf(finding.get("content") == null ? "" : finding.get("content"));
            if (!url.startsWith("https://") || excerpt.isBlank()) continue;
            jdbc.update("INSERT INTO aic_opportunity_evidence(opportunity_id,evidence_type,source_name,source_url,excerpt,verification_status) VALUES (?,'OTHER',?,?,?,'UNVERIFIED')",
                id, "AUTO_RESEARCH: " + title.substring(0, Math.min(120,title.length())), url, excerpt.substring(0, Math.min(12000,excerpt.length())));
            evidenceAdded++;
        }
        audit.record(auth.getName(), "OPPORTUNITY_AUTO_RESEARCH_COMPLETED", "OPPORTUNITY", id,
            Map.of("researchRunId", runId.toString(), "sourceCount", findings.size(), "evidenceAdded", evidenceAdded));
        Map<String,Object> response = new java.util.LinkedHashMap<>(result);
        response.put("researchRunId", runId);
        response.put("evidenceAdded", evidenceAdded);
        response.put("verificationStatus", "UNVERIFIED");
        response.put("ownerReviewRequired", true);
        return response;
    }

    @GetMapping("/{id}/research")
    public Map<String,Object> reports(@PathVariable UUID id, Authentication auth) {
        requireOwner(auth);
        requireOpportunity(id);
        return Map.of(
            "researchReports", jdbc.queryForList("SELECT * FROM aic_research_reports WHERE opportunity_id=? ORDER BY created_at DESC", id),
            "verifications", jdbc.queryForList("SELECT * FROM aic_verifications WHERE opportunity_id=? ORDER BY created_at DESC", id),
            "tests", jdbc.queryForList("SELECT * FROM aic_opportunity_tests WHERE opportunity_id=? ORDER BY created_at DESC", id),
            "researchRuns", jdbc.queryForList("SELECT *,findings_json::text AS findings_json_text,sources_json::text AS sources_json_text FROM aic_research_runs WHERE opportunity_id=? ORDER BY created_at DESC LIMIT 20", id)
        );
    }

    private String json(Object value) { try { return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value == null ? java.util.List.of() : value); } catch (Exception ex) { throw new IllegalStateException("Unable to serialize research result", ex); } }

    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
                auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }

    private Map<String,Object> requireOpportunity(UUID id) {
        try { return jdbc.queryForMap("SELECT * FROM aic_opportunities WHERE id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found");
        }
    }
}
