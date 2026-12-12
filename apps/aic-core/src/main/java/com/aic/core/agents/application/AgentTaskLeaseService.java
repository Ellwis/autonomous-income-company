package com.aic.core.agents.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentTaskLeaseService {
    private static final int MAX_ERROR_LENGTH = 1000;
    private final JdbcTemplate jdbc;
    private final int leaseSeconds;

    public AgentTaskLeaseService(JdbcTemplate jdbc,
            @Value("${aic.task.lease-seconds:30}") int leaseSeconds) {
        this.jdbc = jdbc;
        this.leaseSeconds = Math.max(5, Math.min(leaseSeconds, 3600));
    }

    public long heartbeatIntervalMillis() {
        return Math.max(1000L, (leaseSeconds / 3L) * 1000L);
    }

    @Transactional
    public Optional<Map<String, Object>> claimNext(String workerId) {
        if (workerId == null || workerId.isBlank() || workerId.length() > 120) {
            throw new IllegalArgumentException("A valid worker identity is required");
        }
        List<Map<String, Object>> claimed = jdbc.queryForList("""
            WITH candidate AS (
                SELECT queued.id
                FROM aic_agent_tasks queued
                WHERE queued.status = 'QUEUED' AND queued.available_at <= now()
                  AND (
                    SELECT count(*) FROM aic_agent_tasks active
                    WHERE active.agent_key = queued.agent_key AND active.status = 'RUNNING'
                  ) < COALESCE((
                    SELECT max_concurrent_executions FROM aic_agents
                    WHERE agent_key = queued.agent_key
                  ), 1)
                ORDER BY queued.priority DESC, queued.created_at ASC
                FOR UPDATE OF queued SKIP LOCKED
                LIMIT 1
            )
            UPDATE aic_agent_tasks task
            SET status = 'RUNNING',
                attempt_count = task.attempt_count + 1,
                claimed_by = ?,
                started_at = now(),
                lease_expires_at = now() + make_interval(secs => LEAST(task.timeout_seconds, ?)),
                execution_deadline_at = now() + make_interval(secs => task.timeout_seconds),
                last_heartbeat_at = now(),
                finished_at = NULL
            FROM candidate
            WHERE task.id = candidate.id
            RETURNING task.id, task.task_type, task.input_json::text AS input_json,
                task.attempt_count, task.max_attempts, task.timeout_seconds, task.mission_id,
                COALESCE((SELECT max_tokens_per_execution FROM aic_agents WHERE agent_key=task.agent_key), 4000)
                    AS max_tokens_per_execution
            """, workerId, leaseSeconds);
        if (claimed.isEmpty()) return Optional.empty();

        Map<String, Object> task = claimed.getFirst();
        jdbc.update("""
            INSERT INTO aic_task_attempts(task_id, attempt_number, worker_id, status, lease_expires_at)
            VALUES (?, ?, ?, 'RUNNING', now() + make_interval(secs => LEAST(?, ?)))
            """, task.get("id"), task.get("attempt_count"), workerId, task.get("timeout_seconds"), leaseSeconds);
        if ("EXECUTE_AGENT".equals(task.get("task_type"))) {
            int messageUpdated = jdbc.update("""
                UPDATE aic_agent_messages SET status='PROCESSING'
                WHERE id = (?::jsonb->>'messageId')::uuid AND status='QUEUED'
                """, task.get("input_json"));
            if (messageUpdated != 1) throw new IllegalStateException("Structured agent message is missing or not queued");
        }
        return Optional.of(task);
    }

    @Transactional
    public boolean heartbeat(UUID taskId, String workerId) {
        int updated = jdbc.update("""
            UPDATE aic_agent_tasks
            SET last_heartbeat_at = now(),
                lease_expires_at = LEAST(
                    now() + make_interval(secs => ?), execution_deadline_at)
            WHERE id = ? AND status = 'RUNNING' AND claimed_by = ?
                AND execution_deadline_at > now()
            """, leaseSeconds, taskId, workerId);
        if (updated == 1) {
            jdbc.update("""
                UPDATE aic_task_attempts
                SET last_heartbeat_at = now(),
                    lease_expires_at = (SELECT lease_expires_at FROM aic_agent_tasks WHERE id = ?)
                WHERE task_id = ? AND status = 'RUNNING'
                """, taskId, taskId);
            return true;
        }
        return false;
    }

    @Transactional
    public boolean complete(UUID taskId, String workerId, String resultJson) {
        int updated = jdbc.update("""
            UPDATE aic_agent_tasks
            SET status = 'SUCCEEDED', result_json = ?::jsonb, finished_at = now(),
                error_message = NULL, claimed_by = NULL, lease_expires_at = NULL,
                last_heartbeat_at = now(), failure_classification = NULL
            WHERE id = ? AND status = 'RUNNING' AND claimed_by = ? AND execution_deadline_at > now()
            """, resultJson, taskId, workerId);
        if (updated == 1) {
            jdbc.update("""
                UPDATE aic_task_attempts SET status = 'SUCCEEDED', finished_at = now()
                WHERE task_id = ? AND status = 'RUNNING'
                """, taskId);
            return true;
        }
        return false;
    }

    @Transactional
    public boolean fail(UUID taskId, String workerId, String classification, String reason) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT attempt_count, max_attempts, input_json::text AS input_json, mission_id
            FROM aic_agent_tasks
            WHERE id = ? AND status = 'RUNNING' AND claimed_by = ?
            FOR UPDATE
            """, taskId, workerId);
        if (rows.isEmpty()) return false;

        Map<String, Object> task = rows.getFirst();
        int attempts = ((Number) task.get("attempt_count")).intValue();
        int maxAttempts = ((Number) task.get("max_attempts")).intValue();
        boolean exhausted = attempts >= maxAttempts;
        String status = exhausted ? "FAILED" : "QUEUED";
        String safeReason = truncate(reason == null || reason.isBlank() ? "Task execution failed" : reason);
        String safeClassification = normalizeClassification(classification);

        jdbc.update("""
            UPDATE aic_agent_tasks
            SET status = ?, error_message = ?, failure_classification = ?,
                available_at = CASE WHEN ? = 'QUEUED'
                    THEN now() + make_interval(secs => LEAST(300, (5 * power(2, GREATEST(? - 1, 0)))::integer))
                    ELSE available_at END,
                finished_at = CASE WHEN ? = 'FAILED' THEN now() ELSE NULL END,
                claimed_by = NULL, lease_expires_at = NULL
            WHERE id = ?
            """, status, safeReason, safeClassification, status, attempts, status, taskId);

        jdbc.update("""
            UPDATE aic_task_attempts
            SET status = 'FAILED', finished_at = now(),
                failure_classification = ?, error_message = ?
            WHERE task_id = ? AND status = 'RUNNING'
            """, safeClassification, safeReason, taskId);

        updateAgentMessageStatus(taskId, exhausted ? "FAILED" : "QUEUED", safeReason);
        if (exhausted) {
            insertDeadLetter(taskId, safeClassification, safeReason, attempts, String.valueOf(task.get("input_json")));
            updateMissionFailure(task.get("mission_id"));
        }
        return true;
    }

    @Transactional
    public int recoverExpiredLeases() {
        List<Map<String, Object>> expired = jdbc.queryForList("""
            SELECT id, attempt_count, max_attempts, input_json::text AS input_json, mission_id
            FROM aic_agent_tasks
            WHERE status = 'RUNNING' AND lease_expires_at < now()
            ORDER BY lease_expires_at
            FOR UPDATE SKIP LOCKED
            """);
        int recovered = 0;
        for (Map<String, Object> task : expired) {
            UUID taskId = (UUID) task.get("id");
            int attempts = ((Number) task.get("attempt_count")).intValue();
            int maxAttempts = ((Number) task.get("max_attempts")).intValue();
            boolean exhausted = attempts >= maxAttempts;
            String classification = "WORKER_LEASE_EXPIRED";
            String reason = "Worker lease expired before task completion";

            jdbc.update("""
                UPDATE aic_task_attempts
                SET status = 'EXPIRED', finished_at = now(),
                    failure_classification = ?, error_message = ?
                WHERE task_id = ? AND status = 'RUNNING'
                """, classification, reason, taskId);

            if (exhausted) {
                jdbc.update("""
                    UPDATE aic_agent_tasks SET status = 'FAILED', error_message = ?,
                        failure_classification = ?, finished_at = now(),
                        claimed_by = NULL, lease_expires_at = NULL
                    WHERE id = ? AND status = 'RUNNING'
                    """, reason, classification, taskId);
                insertDeadLetter(taskId, classification, reason, attempts, String.valueOf(task.get("input_json")));
                updateMissionFailure(task.get("mission_id"));
                updateAgentMessageStatus(taskId, "FAILED", reason);
            } else {
                jdbc.update("""
                    UPDATE aic_agent_tasks SET status = 'QUEUED', error_message = ?,
                        failure_classification = ?, available_at = now(),
                        claimed_by = NULL, lease_expires_at = NULL, execution_deadline_at = NULL,
                        finished_at = NULL
                    WHERE id = ? AND status = 'RUNNING'
                    """, reason, classification, taskId);
                updateAgentMessageStatus(taskId, "QUEUED", reason);
            }
            recovered++;
        }
        return recovered;
    }

    @Transactional
    public boolean cancel(UUID taskId, String actor) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT status, mission_id FROM aic_agent_tasks WHERE id = ? FOR UPDATE
            """, taskId);
        if (rows.isEmpty()) return false;
        String status = String.valueOf(rows.getFirst().get("status"));
        if (!"QUEUED".equals(status) && !"RUNNING".equals(status)) return false;

        int updated = jdbc.update("""
            UPDATE aic_agent_tasks
            SET status = 'CANCELLED', cancelled_at = now(), finished_at = now(),
                claimed_by = NULL, lease_expires_at = NULL, error_message = 'Cancelled by ' || ?
            WHERE id = ? AND status IN ('QUEUED', 'RUNNING')
            """, actor == null ? "owner" : actor, taskId);
        if (updated == 1) {
            jdbc.update("""
                UPDATE aic_task_attempts SET status = 'CANCELLED', finished_at = now()
                WHERE task_id = ? AND status = 'RUNNING'
                """, taskId);
            updateMissionAfterCancellation(rows.getFirst().get("mission_id"));
            updateAgentMessageStatus(taskId, "CANCELLED", "Cancelled by owner");
            return true;
        }
        return false;
    }

    @Transactional
    public boolean retryDeadLetter(UUID taskId, String actor) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT attempt_count FROM aic_agent_tasks
            WHERE id = ? AND status = 'FAILED'
            FOR UPDATE
            """, taskId);
        if (rows.isEmpty()) return false;
        int attempts = ((Number) rows.getFirst().get("attempt_count")).intValue();
        int updated = jdbc.update("""
            UPDATE aic_agent_tasks
            SET status = 'QUEUED', max_attempts = GREATEST(max_attempts, ?),
                available_at = now(), finished_at = NULL, cancelled_at = NULL,
                claimed_by = NULL, lease_expires_at = NULL, execution_deadline_at = NULL,
                error_message = NULL
            WHERE id = ? AND status = 'FAILED'
                AND EXISTS (SELECT 1 FROM aic_task_dead_letters WHERE task_id = ? AND resolved_at IS NULL)
            """, attempts + 3, taskId, taskId);
        if (updated == 1) {
            jdbc.update("""
                UPDATE aic_task_dead_letters SET resolved_at = now(), resolution_note = ?
                WHERE task_id = ? AND resolved_at IS NULL
                """, "Manually requeued by " + (actor == null ? "owner" : actor), taskId);
            updateAgentMessageStatus(taskId, "QUEUED", null);
            return true;
        }
        return false;
    }

    private void updateAgentMessageStatus(UUID taskId, String status, String error) {
        jdbc.update("""
            UPDATE aic_agent_messages
            SET status = ?, error_message = ?,
                processed_at = CASE WHEN ? IN ('SUCCEEDED', 'FAILED', 'CANCELLED') THEN now() ELSE NULL END
            WHERE id = (SELECT NULLIF(input_json->>'messageId', '')::uuid FROM aic_agent_tasks WHERE id=?)
            """, status, error, status, taskId);
    }

    private void insertDeadLetter(UUID taskId, String classification, String reason, int attempts, String payload) {
        jdbc.update("""
            INSERT INTO aic_task_dead_letters(task_id, failure_classification, reason, attempts_exhausted, payload_json)
            VALUES (?, ?, ?, ?, ?::jsonb)
            ON CONFLICT (task_id) DO UPDATE SET
                failure_classification = EXCLUDED.failure_classification,
                reason = EXCLUDED.reason,
                attempts_exhausted = EXCLUDED.attempts_exhausted,
                payload_json = EXCLUDED.payload_json,
                failed_at = now(),
                resolved_at = NULL,
                resolution_note = NULL
            """, taskId, classification, reason, attempts, payload);
    }

    private void updateMissionFailure(Object missionId) {
        if (missionId != null) {
            jdbc.update("UPDATE aic_missions SET status='FAILED', completed_at=now() WHERE id=?", missionId);
        }
    }

    private void updateMissionAfterCancellation(Object missionId) {
        if (missionId != null) {
            jdbc.update("""
                UPDATE aic_missions
                SET status = CASE WHEN EXISTS (
                    SELECT 1 FROM aic_agent_tasks WHERE mission_id=? AND status IN ('QUEUED','RUNNING')
                ) THEN 'RUNNING' ELSE 'CANCELLED' END,
                completed_at = CASE WHEN EXISTS (
                    SELECT 1 FROM aic_agent_tasks WHERE mission_id=? AND status IN ('QUEUED','RUNNING')
                ) THEN NULL ELSE now() END
                WHERE id=?
                """, missionId, missionId, missionId);
        }
    }

    private String normalizeClassification(String value) {
        if (value == null || !value.matches("[A-Z0-9_]{1,80}")) return "UNCLASSIFIED";
        return value;
    }

    private String truncate(String value) {
        return value.length() > MAX_ERROR_LENGTH ? value.substring(0, MAX_ERROR_LENGTH) : value;
    }
}
