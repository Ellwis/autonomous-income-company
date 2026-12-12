package com.aic.core.agents.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.aic.core.security.JwtService;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.security.enabled=true",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.session-cookie-secure=false",
    "aic.mfa-required=true",
    "aic.encryption-key=this-is-a-test-encryption-key-with-more-than-32-characters",
    "aic.task.lease-seconds=30",
    "aic.task-poll-interval-ms=3600000",
    "aic.task-recovery-interval-ms=3600000"
})
@AutoConfigureMockMvc
class AgentTaskLeaseServiceIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private AgentTaskLeaseService leases;
    @Autowired private AgentTaskService taskService;

    @AfterEach
    void cleanUp() {
        jdbc.update("""
            DELETE FROM aic_missions
            WHERE id IN (SELECT mission_id FROM aic_agent_tasks
                WHERE idempotency_key LIKE 'lease-test:%'
                   OR input_json->>'goal' = 'Find and validate a software service opportunity')
            """);
        jdbc.update("""
            DELETE FROM aic_agent_tasks
            WHERE idempotency_key LIKE 'lease-test:%'
               OR input_json->>'goal' = 'Find and validate a software service opportunity'
            """);
    }

    @Test
    void missionCreationPersistsValidatedPriority() {
        UUID task = taskService.createMissionAndTask("Priority mission", "PLAN_MISSION", "CEO_PLANNER",
            Map.of("missionDescription", "A sufficiently long mission description", "priority", 75),
            "lease-test:priority-" + UUID.randomUUID(), 75);

        assertThat(jdbc.queryForObject("SELECT priority FROM aic_agent_tasks WHERE id=?", Integer.class, task))
            .isEqualTo(75);
    }

    @Test
    void taskCreationWithoutClientKeyUsesDeterministicPayloadIdempotency() {
        Map<String, Object> input = Map.of(
            "missionDescription", "A stable mission description for idempotency",
            "goal", "Find and validate a software service opportunity"
        );
        UUID first = taskService.createMissionAndTask("Stable mission", "PLAN_MISSION", "CEO_PLANNER",
            input, null, 10);
        UUID duplicate = taskService.createMissionAndTask("Stable mission", "PLAN_MISSION", "CEO_PLANNER",
            input, null, 10);

        assertThat(duplicate).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE id=?", Integer.class, first))
            .isEqualTo(1);
    }

    @Test
    void claimsHighestPriorityTaskAtomicallyAndCreatesAttemptHistory() {
        UUID low = insertTask("LOW", 1, 3);
        UUID high = insertTask("HIGH", 90, 3);

        Map<String, Object> claimed = leases.claimNext("worker-test").orElseThrow();

        assertThat(claimed.get("id")).isEqualTo(high);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, high))
            .isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT claimed_by FROM aic_agent_tasks WHERE id=?", String.class, high))
            .isEqualTo("worker-test");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_task_attempts WHERE task_id=?", Integer.class, high))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, low))
            .isEqualTo("QUEUED");
    }

    @Test
    void recoversExpiredLeaseAndMakesTaskClaimableAgain() {
        UUID task = insertTask("RECOVER", 10, 3);
        assertThat(leases.claimNext("worker-crashed")).isPresent();
        jdbc.update("UPDATE aic_agent_tasks SET lease_expires_at=now()-interval '1 second' WHERE id=?", task);

        int recovered = leases.recoverExpiredLeases();

        assertThat(recovered).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("QUEUED");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_task_attempts WHERE task_id=?", String.class, task))
            .isEqualTo("EXPIRED");
        assertThat(leases.claimNext("worker-recovered")).isPresent();
    }

    @Test
    void sendsExhaustedExpiredTaskToDeadLetterQueue() {
        UUID task = insertTask("EXHAUSTED", 10, 1);
        assertThat(leases.claimNext("worker-crashed")).isPresent();
        jdbc.update("UPDATE aic_agent_tasks SET lease_expires_at=now()-interval '1 second' WHERE id=?", task);

        leases.recoverExpiredLeases();

        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_task_dead_letters WHERE task_id=?", Integer.class, task))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_task_attempts WHERE task_id=?", String.class, task))
            .isEqualTo("EXPIRED");
    }

    @Test
    void failureIsRecordedAndRetryIsScheduledWithClassification() {
        UUID task = insertTask("FAIL", 10, 3);
        assertThat(leases.claimNext("worker-test")).isPresent();

        leases.fail(task, "worker-test", "UPSTREAM_TIMEOUT", "Agent Runtime timed out");

        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("QUEUED");
        assertThat(jdbc.queryForObject("SELECT failure_classification FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("UPSTREAM_TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_task_attempts WHERE task_id=?", String.class, task))
            .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_task_dead_letters WHERE task_id=?", Integer.class, task))
            .isZero();
    }

    @Test
    void claimRespectsPerAgentConcurrentExecutionLimit() {
        UUID first = insertTask("AGENT_LIMIT_FIRST", 20, 3);
        UUID second = insertTask("AGENT_LIMIT_SECOND", 10, 3);

        assertThat(leases.claimNext("worker-one")).isPresent();
        assertThat(leases.claimNext("worker-two")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, first))
            .isEqualTo("RUNNING");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, second))
            .isEqualTo("QUEUED");
    }

    @Test
    void heartbeatRenewsOnlyTheOwningWorkersLeaseAndNeverPastTheDeadline() {
        UUID task = insertTask("HEARTBEAT", 10, 3);
        assertThat(leases.claimNext("worker-owner")).isPresent();

        assertThat(leases.heartbeat(task, "another-worker")).isFalse();
        assertThat(leases.heartbeat(task, "worker-owner")).isTrue();
        assertThat(jdbc.queryForObject(
            "SELECT lease_expires_at <= execution_deadline_at FROM aic_agent_tasks WHERE id=?",
            Boolean.class, task)).isTrue();
    }

    @Test
    void cancellationStopsAnOwnedRunningTaskFromBeingCompleted() {
        UUID task = insertTask("CANCEL", 10, 3);
        assertThat(leases.claimNext("worker-test")).isPresent();

        assertThat(leases.cancel(task, "owner@aic.test")).isTrue();
        assertThat(leases.complete(task, "worker-test", "{}")).isFalse();
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_task_attempts WHERE task_id=?", String.class, task))
            .isEqualTo("CANCELLED");
    }

    @Test
    void ownerCanRequeueDeadLetterAndPreserveTheAttemptHistory() {
        UUID task = insertTask("RETRY_DLQ", 10, 1);
        assertThat(leases.claimNext("worker-test")).isPresent();
        leases.fail(task, "worker-test", "UPSTREAM_ERROR", "Permanent upstream failure");

        assertThat(leases.retryDeadLetter(task, "owner@aic.test")).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("QUEUED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_task_attempts WHERE task_id=?", Integer.class, task))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT resolved_at IS NOT NULL FROM aic_task_dead_letters WHERE task_id=?", Boolean.class, task))
            .isTrue();
    }

    @Test
    void cancelApiRequiresOwnerSessionAndWritesAnAuditEvent() throws Exception {
        UUID task = insertTask("API_CANCEL", 10, 3);
        assertThat(leases.claimNext("api-worker")).isPresent();

        mockMvc.perform(post("/api/v1/tasks/" + task + "/cancel"))
            .andExpect(status().isForbidden());

        Cookie session = new Cookie("AIC_SESSION", jwt.issue("owner@aic.test", 3600));
        mockMvc.perform(post("/api/v1/tasks/" + task + "/cancel").cookie(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_audit_log WHERE action='TASK_CANCELLED' AND resource_id=?",
            Integer.class, task)).isEqualTo(1);
        mockMvc.perform(get("/api/v1/tasks/" + task + "/attempts").cookie(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].status").value("CANCELLED"));
    }

    @Test
    void concurrentWorkersCannotClaimTheSameTask() throws Exception {
        UUID task = insertTask("CONCURRENT", 10, 3);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> {
                start.await();
                return leases.claimNext("worker-one").isPresent();
            });
            var second = pool.submit(() -> {
                start.await();
                return leases.claimNext("worker-two").isPresent();
            });
            start.countDown();

            int successfulClaims = (first.get() ? 1 : 0) + (second.get() ? 1 : 0);
            assertThat(successfulClaims).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_task_attempts WHERE task_id=?", Integer.class, task))
                .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void deadLetterCanBeResolvedAndReopenedAfterAnotherExhaustedRetryCycle() {
        UUID task = insertTask("DLQ_REOPEN", 10, 1);
        assertThat(leases.claimNext("worker-one")).isPresent();
        leases.fail(task, "worker-one", "UPSTREAM_ERROR", "First failure");
        assertThat(leases.retryDeadLetter(task, "owner")).isTrue();

        for (int attempt = 2; attempt <= 4; attempt++) {
            assertThat(leases.claimNext("worker-" + attempt)).isPresent();
            leases.fail(task, "worker-" + attempt, "UPSTREAM_ERROR", "Retry failure " + attempt);
            jdbc.update("UPDATE aic_agent_tasks SET available_at=now() WHERE id=?", task);
        }

        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?", String.class, task))
            .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT resolved_at IS NULL FROM aic_task_dead_letters WHERE task_id=?", Boolean.class, task))
            .isTrue();
        assertThat(jdbc.queryForObject("SELECT attempts_exhausted FROM aic_task_dead_letters WHERE task_id=?", Integer.class, task))
            .isEqualTo(4);
    }

    private UUID insertTask(String type, int priority, int maxAttempts) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_agent_tasks(id, agent_key, task_type, status, input_json, idempotency_key,
                priority, max_attempts, timeout_seconds)
            VALUES (?, 'CEO_PLANNER', ?, 'QUEUED', '{}'::jsonb, ?, ?, ?, 60)
            """, id, type, "lease-test:" + id, priority, maxAttempts);
        return id;
    }
}
