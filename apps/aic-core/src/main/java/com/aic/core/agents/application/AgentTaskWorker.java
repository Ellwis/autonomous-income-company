package com.aic.core.agents.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

@Component
public class AgentTaskWorker {
    private static final Logger log = LoggerFactory.getLogger(AgentTaskWorker.class);
    private final AgentTaskLeaseService leases;
    private final AgentTaskResultService results;
    private final ObjectMapper mapper;
    private final AgentRuntimeClient runtime;
    private final String workerId = "core-" + UUID.randomUUID();
    private final ScheduledExecutorService heartbeatExecutor;

    public AgentTaskWorker(AgentTaskLeaseService leases, AgentTaskResultService results,
            ObjectMapper mapper, AgentRuntimeClient runtime,
            @Value("${aic.demo-mode:true}") boolean demoMode) {
        this.leases = leases;
        this.results = results;
        this.mapper = mapper;
        this.runtime = runtime;
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "aic-task-lease-heartbeat");
            thread.setDaemon(true);
            return thread;
        };
        this.heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(factory);
    }

    @PreDestroy
    public void stopHeartbeatExecutor() {
        heartbeatExecutor.shutdown();
        try {
            if (!heartbeatExecutor.awaitTermination(5, TimeUnit.SECONDS)) heartbeatExecutor.shutdownNow();
        } catch (InterruptedException ex) {
            heartbeatExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Scheduled(fixedDelayString = "${aic.task-poll-interval-ms:5000}")
    public void processQueuedTasks() {
        for (int i = 0; i < 5; i++) {
            var claimed = leases.claimNext(workerId);
            if (claimed.isEmpty()) return;
            Map<String, Object> task = claimed.get();
            UUID id = (UUID) task.get("id");
            ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleAtFixedRate(
                () -> {
                    try {
                        if (!leases.heartbeat(id, workerId)) {
                            log.warn("Lease heartbeat rejected for task {}; execution deadline may have expired", id);
                        }
                    } catch (Exception ex) {
                        log.error("Lease heartbeat failed for task {}", id, ex);
                    }
                },
                leases.heartbeatIntervalMillis(),
                leases.heartbeatIntervalMillis(),
                TimeUnit.MILLISECONDS
            );
            try {
                String type = String.valueOf(task.get("task_type"));
                Map<String, Object> input = mapper.readValue(
                    String.valueOf(task.get("input_json")), new TypeReference<>() {});
                Map<String, Object> result = runtime.withTaskId(id, () -> switch (type) {
                    case "ANALYZE_OPPORTUNITY" -> runtime.analyze(input);
                    case "DRAFT_PROPOSAL" -> runtime.draftProposal(input);
                    case "PLAN_MISSION" -> runtime.plan(input);
                    case "EXECUTE_AGENT" -> runtime.executeAgent(input);
                    default -> throw new IllegalArgumentException("Unsupported task type: " + type);
                });

                if ("BLOCKED".equals(result.get("status"))) throw new IllegalArgumentException("NO_EXECUTABLE_CONNECTOR: template cannot execute income work");
                if ("error".equals(result.get("mode"))) throw new IllegalStateException("LLM_FAILED: "+result.getOrDefault("llmError","UNKNOWN"));
                heartbeat.cancel(false);
                int maxTokens = ((Number) task.get("max_tokens_per_execution")).intValue();
                String serializedResult = mapper.writeValueAsString(result);
                if (serializedResult.getBytes(StandardCharsets.UTF_8).length > maxTokens * 4L) {
                    throw new IllegalStateException("Agent output exceeded its configured execution budget");
                }
                if (!results.complete(id, workerId, type, input, result)) {
                    log.warn("Task {} is no longer owned by worker {}; result was discarded", id, workerId);
                }
            } catch (Exception ex) {
                heartbeat.cancel(false);
                String classification = classify(ex);
                leases.fail(id, workerId, classification, safeMessage(ex));
                log.error("AIC task {} failed (classification={}): {}", id, classification, safeMessage(ex));
            }
        }
    }

    @Scheduled(fixedDelayString = "${aic.task-recovery-interval-ms:10000}")
    public void recoverExpiredTasks() {
        int recovered = leases.recoverExpiredLeases();
        if (recovered > 0) log.warn("Recovered {} expired AIC task lease(s)", recovered);
    }

    private String classify(Exception ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException || cause instanceof TimeoutException) return "UPSTREAM_TIMEOUT";
        }
        if (ex instanceof ResourceAccessException) return "UPSTREAM_UNAVAILABLE";
        if (ex instanceof RestClientException) return "UPSTREAM_ERROR";
        if (ex instanceof IllegalArgumentException) return "INVALID_TASK";
        return "INTERNAL_ERROR";
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        return message.length() > 900 ? message.substring(0, 900) : message;
    }
}
