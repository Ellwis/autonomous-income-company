package com.aic.core.agents.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentOptimizationController {
    public record DecisionRequest(boolean accepted, @Size(max=2000) String note) {}
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public AgentOptimizationController(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc; this.audit = audit;
    }

    @GetMapping("/performance")
    public Map<String,Object> performance() {
        return Map.of(
            "agents", jdbc.queryForList("""
                SELECT a.agent_key,a.name,a.department,a.enabled,
                  count(t.id) AS total_tasks,
                  count(t.id) FILTER (WHERE t.status='SUCCEEDED') AS succeeded_tasks,
                  count(t.id) FILTER (WHERE t.status='FAILED') AS failed_tasks,
                  count(t.id) FILTER (WHERE t.status IN ('QUEUED','RUNNING')) AS pending_tasks
                FROM aic_agents a LEFT JOIN aic_agent_tasks t ON t.agent_key=a.agent_key
                GROUP BY a.agent_key,a.name,a.department,a.enabled ORDER BY a.department,a.name
                """)
        );
    }

    @PostMapping("/optimization-review")
    @Transactional
    public Map<String,Object> createReview(Authentication auth) {
        var metrics = jdbc.queryForList("""
            SELECT a.agent_key,a.name,
              count(t.id) AS total_tasks,
              count(t.id) FILTER (WHERE t.status='SUCCEEDED') AS succeeded,
              count(t.id) FILTER (WHERE t.status='FAILED') AS failed
            FROM aic_agents a LEFT JOIN aic_agent_tasks t ON t.agent_key=a.agent_key
            GROUP BY a.agent_key,a.name ORDER BY a.agent_key
            """);
        int created = 0;
        for (var metric : metrics) {
            long total = ((Number) metric.get("total_tasks")).longValue();
            long failed = ((Number) metric.get("failed")).longValue();
            long succeeded = ((Number) metric.get("succeeded")).longValue();
            String title;
            String rationale;
            String type;
            if (total == 0) {
                type = "ENABLEMENT_REVIEW";
                title = "Review activation scope for " + metric.get("name");
                rationale = "This agent has no execution history. Validate its allowed tools and assign a small, measurable demo task before enabling it.";
            } else if (failed > 0 && failed >= succeeded) {
                type = "RELIABILITY_REVIEW";
                title = "Investigate failures for " + metric.get("name");
                rationale = "Observed " + failed + " failed task(s) and " + succeeded + " successful task(s). Inspect error evidence and improve the workflow before assigning more work.";
            } else {
                continue;
            }
            UUID id = UUID.randomUUID();
            jdbc.update("""
                INSERT INTO aic_optimization_recommendations(id,agent_key,recommendation_type,title,rationale,evidence_json,status)
                VALUES (?,?,?,?,?,jsonb_build_object('totalTasks',?,'succeeded',?,'failed',?),'PROPOSED')
                """, id, metric.get("agent_key"), type, title, rationale, total, succeeded, failed);
            created++;
        }
        audit.record(auth.getName(), "AGENT_OPTIMIZATION_REVIEW_CREATED", "AGENT_WORKFORCE", null,
            Map.of("recommendationsCreated", created));
        return Map.of("recommendationsCreated", created, "status", "PROPOSED",
            "policy", "Recommendations never change agent permissions, budgets or enablement automatically.");
    }

    @GetMapping("/optimization-recommendations")
    public Map<String,Object> recommendations(@RequestParam(defaultValue="PROPOSED") String status) {
        return Map.of("data", jdbc.queryForList("""
            SELECT * FROM aic_optimization_recommendations
            WHERE (?='ALL' OR status=?) ORDER BY created_at DESC LIMIT 200
            """, status.toUpperCase(), status.toUpperCase()));
    }

    @PostMapping("/optimization-recommendations/{id}/decision")
    @Transactional
    public Map<String,Object> decide(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request,
                                     Authentication auth) {
        var rows = jdbc.queryForList("SELECT * FROM aic_optimization_recommendations WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Recommendation not found");
        if (!"PROPOSED".equals(rows.getFirst().get("status")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Recommendation has already been decided");
        String status = request.accepted() ? "ACCEPTED" : "REJECTED";
        jdbc.update("""
            UPDATE aic_optimization_recommendations SET status=?, owner_note=?, decided_at=now() WHERE id=?
            """, status, request.note(), id);
        audit.record(auth.getName(), "OPTIMIZATION_RECOMMENDATION_" + status, "OPTIMIZATION_RECOMMENDATION", id,
            Map.of("note", request.note() == null ? "" : request.note()));
        return jdbc.queryForMap("SELECT * FROM aic_optimization_recommendations WHERE id=?", id);
    }
}
