package com.aic.core.agents.application;

import com.aic.core.system.application.AuditService;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AgentToolInvocationService {
    private final AgentToolRegistryService registry;
    private final AgentSchemaValidator validator;
    private final AgentMemoryService memory;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final java.util.concurrent.ExecutorService executor = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "aic-agent-tool");
        thread.setDaemon(true);
        return thread;
    });

    public AgentToolInvocationService(AgentToolRegistryService registry, AgentSchemaValidator validator,
            AgentMemoryService memory, JdbcTemplate jdbc, AuditService audit) {
        this.registry = registry;
        this.validator = validator;
        this.memory = memory;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public Object invoke(String agentKey, String toolKey, Map<String, Object> input) {
        AgentToolRegistryService.ToolDefinition tool = registry.requireAllowed(agentKey, toolKey);
        validator.validate(tool.inputSchema(), input == null ? Map.of() : input);
        if ("HIGH".equals(tool.riskLevel()) || "CRITICAL".equals(tool.riskLevel())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner approval is required for this tool risk level");
        }

        Future<Object> future = executor.submit(() -> execute(tool, agentKey, input == null ? Map.of() : input));
        try {
            Object result = future.get(tool.timeoutSeconds(), TimeUnit.SECONDS);
            if (result instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> output = (Map<String, Object>) map;
                validator.validate(tool.outputSchema(), output);
            }
            audit.record("agent:" + agentKey, "AGENT_TOOL_INVOKED", "TOOL", null,
                Map.of("toolKey", toolKey, "riskLevel", tool.riskLevel()));
            return result;
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Agent tool execution timed out");
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Agent tool execution was interrupted");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof ResponseStatusException responseStatus) throw responseStatus;
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Agent tool execution failed");
        }
    }

    @PreDestroy
    public void stopExecutor() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("unchecked")
    private Object execute(AgentToolRegistryService.ToolDefinition tool, String agentKey,
            Map<String, Object> input) {
        return switch (tool.executorKey()) {
            case "MEMORY_SEARCH" -> Map.of("items", memory.search(agentKey, String.valueOf(input.get("query")),
                input.get("memoryType") == null ? null : String.valueOf(input.get("memoryType")),
                input.get("limit") instanceof Number number ? number.intValue() : 10));
            case "MEMORY_STORE" -> {
                Object content = input.get("content");
                if (!(content instanceof Map<?, ?> map))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory content must be an object");
                UUID id = memory.storePrivate(agentKey, String.valueOf(input.get("memoryType")),
                    input.get("namespace") == null ? "default" : String.valueOf(input.get("namespace")),
                    String.valueOf(input.get("summary")), (Map<String, Object>) map,
                    input.get("expiresAt") == null ? null : OffsetDateTime.parse(String.valueOf(input.get("expiresAt"))),
                    "agent:" + agentKey);
                yield Map.of("memoryId", id.toString());
            }
            case "OPPORTUNITY_READ" -> {
                UUID opportunityId = UUID.fromString(String.valueOf(input.get("opportunityId")));
                try {
                    yield jdbc.queryForMap("""
                        SELECT id,title,description,source_name,source_url,category,currency,
                            budget_min,budget_max,status,fit_score,risk_score,estimated_hours,
                            analysis_json::text AS analysis_json
                        FROM aic_opportunities WHERE id=?
                        """, opportunityId);
                } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found");
                }
            }
            default -> throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
                "This tool executor is registered but not enabled in Phase 1");
        };
    }
}
