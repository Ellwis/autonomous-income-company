package com.aic.core.agents.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AgentTaskWorker {
    private static final Logger log = LoggerFactory.getLogger(AgentTaskWorker.class);
    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final AgentRuntimeClient runtime;

    public AgentTaskWorker(JdbcTemplate jdbc, StringRedisTemplate redis, ObjectMapper mapper,
            AgentRuntimeClient runtime, @Value("${aic.demo-mode:true}") boolean demoMode) {
        this.jdbc = jdbc; this.redis = redis; this.mapper = mapper; this.runtime = runtime;
    }

    @Scheduled(fixedDelayString = "${aic.task-poll-interval-ms:5000}")
    public void processQueuedTasks() {
        var tasks = jdbc.queryForList("SELECT id, task_type, input_json::text AS input_json, attempt_count, max_attempts FROM aic_agent_tasks WHERE status='QUEUED' AND available_at <= now() ORDER BY created_at ASC LIMIT 5");
        for (var task : tasks) {
            UUID id = (UUID) task.get("id");
            String lockKey = "aic:task-lock:" + id;
            boolean locked = false;
            try { locked = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lockKey, "worker", Duration.ofMinutes(3))); }
            catch (Exception ex) { log.warn("Redis lock unavailable for task {}; DB atomic claim remains active", id); }
            if (!claim(id)) { if (locked) redis.delete(lockKey); continue; }
            try {
                String type = String.valueOf(task.get("task_type"));
                Map<String, Object> input = mapper.readValue(String.valueOf(task.get("input_json")), new TypeReference<>() {});
                Map<String, Object> result = switch (type) {
                    case "ANALYZE_OPPORTUNITY" -> runtime.analyze(input);
                    case "DRAFT_PROPOSAL" -> runtime.draftProposal(input);
                    case "PLAN_MISSION" -> runtime.plan(input);
                    default -> throw new IllegalArgumentException("Unsupported task type: " + type);
                };
                jdbc.update("UPDATE aic_agent_tasks SET status='SUCCEEDED', result_json=?::jsonb, finished_at=now(), error_message=NULL WHERE id=?",
                    mapper.writeValueAsString(result), id);
                if (input.get("opportunityId") != null) {
                    UUID opportunityId = UUID.fromString(String.valueOf(input.get("opportunityId")));
                    if ("ANALYZE_OPPORTUNITY".equals(type)) {
                        Map<String, Object> analysis = (Map<String, Object>) result.get("analysis");
                        jdbc.update("""
                            UPDATE aic_opportunities SET analysis_json=?::jsonb, fit_score=?, risk_score=?, estimated_hours=?,
                                status='ANALYZED', updated_at=now() WHERE id=?
                            """, mapper.writeValueAsString(analysis), analysis.get("fitScore"), analysis.get("riskScore"),
                            analysis.get("estimatedHours"), opportunityId);
                    } else if ("DRAFT_PROPOSAL".equals(type)) {
                        jdbc.update("UPDATE aic_opportunities SET proposal_draft=?, status='PROPOSAL_DRAFT', updated_at=now() WHERE id=?",
                            result.get("proposal"), opportunityId);
                    }
                }
                jdbc.update("""
                    UPDATE aic_missions
                    SET status=CASE WHEN EXISTS (
                        SELECT 1 FROM aic_agent_tasks t
                        WHERE t.mission_id=aic_missions.id AND t.status IN ('QUEUED','RUNNING')
                    ) THEN 'RUNNING' ELSE 'COMPLETED' END,
                    completed_at=CASE WHEN EXISTS (
                        SELECT 1 FROM aic_agent_tasks t
                        WHERE t.mission_id=aic_missions.id AND t.status IN ('QUEUED','RUNNING')
                    ) THEN NULL ELSE now() END
                    WHERE id=(SELECT mission_id FROM aic_agent_tasks WHERE id=?)
                    """, id);
            } catch (Exception ex) {
                int attempts = ((Number) task.get("attempt_count")).intValue() + 1;
                int maxAttempts = ((Number) task.get("max_attempts")).intValue();
                String status = attempts >= maxAttempts ? "FAILED" : "QUEUED";
                jdbc.update("""
                    UPDATE aic_agent_tasks
                    SET status=?, attempt_count=?, error_message=?,
                        available_at=CASE WHEN ?='QUEUED'
                            THEN now() + make_interval(secs => LEAST(300, (5 * power(2, ?))::integer))
                            ELSE available_at END,
                        finished_at=CASE WHEN ?='FAILED' THEN now() ELSE NULL END
                    WHERE id=?
                    """, status, attempts, safeMessage(ex), status, attempts, status, id);
                if ("FAILED".equals(status)) jdbc.update("UPDATE aic_missions SET status='FAILED', completed_at=now() WHERE id=(SELECT mission_id FROM aic_agent_tasks WHERE id=?)", id);
                log.error("AIC task {} failed (attempt {}): {}", id, attempts, safeMessage(ex));
            } finally {
                if (locked) try { redis.delete(lockKey); } catch (Exception ignored) { }
            }
        }
    }

    private boolean claim(UUID id) {
        return jdbc.update("UPDATE aic_agent_tasks SET status='RUNNING', attempt_count=attempt_count+1, started_at=now() WHERE id=? AND status='QUEUED'", id) == 1;
    }
    private String safeMessage(Exception ex) {
        String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        return message.length() > 900 ? message.substring(0, 900) : message;
    }
}
