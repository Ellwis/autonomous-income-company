package com.aic.core.agents.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/agents/learning")
public class AgentLearningController {
    public record OutcomeRequest(@NotBlank String agentKey, UUID taskId, @NotBlank String outcomeType,
        @Size(max=3000) String expectedResult, @NotBlank @Size(min=5,max=8000) String actualResult,
        @NotNull @Min(0) @Max(100) Integer qualityScore, @Size(max=4000) String ownerFeedback, Map<String,Object> evidence) {}
    private final JdbcTemplate jdbc; private final AuditService audit;
    private final boolean securityEnabled;
    public AgentLearningController(JdbcTemplate jdbc, AuditService audit,
            @org.springframework.beans.factory.annotation.Value("${aic.security.enabled:false}") boolean securityEnabled) {
        this.jdbc = jdbc; this.audit = audit; this.securityEnabled = securityEnabled;
    }

    @PostMapping("/outcomes") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> record(@Valid @RequestBody OutcomeRequest request, Authentication auth) {
        requireOwner(auth);
        String agentKey = request.agentKey().toUpperCase();
        if (jdbc.queryForList("SELECT agent_key FROM aic_agents WHERE agent_key=?", agentKey).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found");
        if (request.taskId() != null && jdbc.queryForList("SELECT id FROM aic_agent_tasks WHERE id=? AND agent_key=?", request.taskId(), agentKey).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Task does not belong to the supplied agent");
        String type = request.outcomeType().toUpperCase();
        if (!java.util.Set.of("SUCCESS","PARTIAL","FAILURE","CANCELLED").contains(type)) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid outcome type");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_agent_outcomes(id,agent_key,task_id,outcome_type,expected_result,actual_result,quality_score,owner_feedback,evidence_json,recorded_by) VALUES (?,?,?,?,?,?,?,?,?::jsonb,?)", id, agentKey, request.taskId(), type, request.expectedResult(), request.actualResult(), request.qualityScore(),
            request.ownerFeedback(), json(request.evidence()), auth.getName());
        audit.record(auth.getName(), "AGENT_OUTCOME_RECORDED", "AGENT_OUTCOME", id, Map.of("agentKey", agentKey, "outcomeType", type, "qualityScore", request.qualityScore()));
        return jdbc.queryForMap("SELECT * FROM aic_agent_outcomes WHERE id=?", id);
    }

    @GetMapping("/outcomes") public Map<String,Object> outcomes(@RequestParam(required=false) String agentKey, Authentication auth) {
        requireOwner(auth);
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_agent_outcomes WHERE (? IS NULL OR agent_key=?) ORDER BY created_at DESC LIMIT 300", agentKey, agentKey));
    }

    @PostMapping("/review") @Transactional
    public Map<String,Object> review(Authentication auth) {
        requireOwner(auth);
        return runReview(auth.getName());
    }

    @Scheduled(cron = "${aic.learning.review-cron:0 15 3 * * *}", zone = "UTC")
    @Transactional
    public void scheduledReview() {
        runReview("AIC_LEARNING_ENGINE");
    }

    @GetMapping("/profiles")
    public Map<String,Object> profiles(Authentication auth) {
        requireOwner(auth);
        return Map.of("data", jdbc.queryForList("SELECT p.*,a.name AS agent_name FROM aic_agent_behavior_profiles p JOIN aic_agents a ON a.agent_key=p.agent_key ORDER BY a.name"));
    }

    private Map<String,Object> runReview(String actor) {
        var metrics = jdbc.queryForList("SELECT agent_key,count(*) AS total,avg(quality_score) AS avg_quality, count(*) FILTER (WHERE outcome_type='FAILURE') AS failures, count(*) FILTER (WHERE outcome_type='SUCCESS') AS successes FROM aic_agent_outcomes WHERE created_at >= now()-interval '30 days' GROUP BY agent_key ORDER BY agent_key");
        int created = 0;
        int profilesUpdated = 0;
        for (var metric : metrics) {
            long total = ((Number) metric.get("total")).longValue();
            long failures = ((Number) metric.get("failures")).longValue();
            long successes = ((Number) metric.get("successes")).longValue();
            double quality = ((Number) metric.get("avg_quality")).doubleValue();
            String key = String.valueOf(metric.get("agent_key"));
            if (total >= 5) profilesUpdated += updateBehaviorProfile(key, total, failures, successes, quality, actor);
            if (total < 3 || (failures == 0 && quality >= 75)) continue;
            if (!jdbc.queryForList("SELECT id FROM aic_optimization_recommendations WHERE agent_key=? AND recommendation_type IN ('RELIABILITY_REVIEW','QUALITY_REVIEW') AND status='PROPOSED' AND created_at >= now()-interval '30 days' LIMIT 1", key).isEmpty()) continue;
            UUID id = UUID.randomUUID();
            String title = failures > 0 ? "Review recurring failures for " + key : "Improve output quality for " + key;
            String rationale = "30-day evidence: " + total + " evaluated outcomes, " + failures + " failures, average quality " + String.format(java.util.Locale.ROOT, "%.1f", quality) + ". A bounded behavior profile may already have been adjusted automatically; inspect the change history before proposing further changes.";
            jdbc.update("INSERT INTO aic_optimization_recommendations(id,agent_key,recommendation_type,title,rationale,evidence_json,status) VALUES (?,?,?,?,?,jsonb_build_object('periodDays',30,'total',?,'failures',?,'successes',?,'averageQuality',?),'PROPOSED')",
                id, key, failures > 0 ? "RELIABILITY_REVIEW" : "QUALITY_REVIEW", title, rationale, total, failures, successes, quality);
            created++;
        }
        audit.record(actor, "AGENT_LEARNING_REVIEW_CREATED", "AGENT_WORKFORCE", null,
            Map.of("recommendationsCreated", created, "profilesUpdated", profilesUpdated, "periodDays", 30));
        return Map.of("recommendationsCreated", created, "profilesUpdated", profilesUpdated, "periodDays", 30,
            "automaticBehaviorUpdates", true,
            "policy", "AIC automatically tunes bounded strategy scoring weights using at least five recent outcomes. It never changes prompts, permissions, tools, budgets, model access or execution status.");
    }

    private int updateBehaviorProfile(String agentKey, long total, long failures, long successes, double quality, String actor) {
        double failureRate = total == 0 ? 0 : (double) failures / total;
        double fitWeight = failureRate >= 0.30 ? 0.55 : (successes >= total * 0.80 && quality >= 85 ? 0.70 : 0.65);
        double riskWeight = 1.0 - fitWeight;
        int effortPenalty = failureRate >= 0.30 ? 25 : (quality >= 85 ? 15 : 20);
        java.util.List<String> rules = new java.util.ArrayList<>();
        if (failureRate >= 0.30) rules.add("Prioritize lower-risk opportunities and require stronger evidence before recommending execution.");
        if (quality < 75) rules.add("State assumptions and missing acceptance criteria explicitly before ranking or proposing work.");
        if (successes >= total * 0.80 && quality >= 85) rules.add("Preserve the current successful strategy; avoid unnecessary complexity.");
        Map<String,Object> profile = Map.of("rules", rules, "strategyWeights", Map.of("fit", fitWeight, "risk", riskWeight, "effortPenalty", effortPenalty));
        String nextJson;
        try { nextJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(profile); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
        var previousRows = jdbc.queryForList("SELECT profile_version,guidance_json::text AS guidance_json FROM aic_agent_behavior_profiles WHERE agent_key=? FOR UPDATE", agentKey);
        String previousJson = previousRows.isEmpty() ? "{}" : String.valueOf(previousRows.getFirst().get("guidance_json"));
        if (!previousRows.isEmpty() && sameJson(previousJson, nextJson)) return 0;
        int version = previousRows.isEmpty() ? 1 : ((Number) previousRows.getFirst().get("profile_version")).intValue() + 1;
        jdbc.update("INSERT INTO aic_agent_behavior_profiles(agent_key,profile_version,guidance_json,source_window_days,evidence_count,average_quality,updated_at,updated_by) VALUES (?,?,?::jsonb,30,?,?,now(),?) ON CONFLICT(agent_key) DO UPDATE SET profile_version=EXCLUDED.profile_version,guidance_json=EXCLUDED.guidance_json,source_window_days=30,evidence_count=EXCLUDED.evidence_count,average_quality=EXCLUDED.average_quality,updated_at=now(),updated_by=EXCLUDED.updated_by",
            agentKey, version, nextJson, total, quality, actor);
        jdbc.update("INSERT INTO aic_agent_behavior_changes(agent_key,profile_version,previous_profile,new_profile,evidence_json,applied_by) VALUES (?,?,?::jsonb,?::jsonb,?::jsonb,?)",
            agentKey, version, previousJson, nextJson, json(Map.of("periodDays",30,"total",total,"failures",failures,"successes",successes,"averageQuality",quality)), actor);
        return 1;
    }

    private boolean sameJson(String first, String second) {
        try { var mapper = new com.fasterxml.jackson.databind.ObjectMapper(); return mapper.readTree(first).equals(mapper.readTree(second)); }
        catch (Exception ex) { return false; }
    }
    private String json(Map<String,Object> value) {
        try { return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private void requireOwner(Authentication auth) {
        if (!securityEnabled) return;
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName()) ||
                auth.getAuthorities().stream().noneMatch(a -> "ROLE_OWNER".equals(a.getAuthority())))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Owner authentication is required");
    }
}
