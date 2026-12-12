package com.aic.core.agents.api;

import com.aic.core.agents.application.AgentMemoryService;
import com.aic.core.agents.application.AgentOrchestrator;
import com.aic.core.agents.application.AgentRegistryService;
import com.aic.core.agents.application.AgentToolInvocationService;
import com.aic.core.agents.application.AgentToolRegistryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AgentRegistryController {
    public record SubmitMessageRequest(@NotNull Map<String, Object> input,
        @Min(0) @Max(100) Integer priority, String correlationId) {}
    public record StoreMemoryRequest(@NotBlank String memoryType,
        @Size(max=120) String namespace, @NotBlank @Size(max=1000) String summary,
        @NotNull Map<String, Object> content, String visibility, String expiresAt) {}
    public record InvokeToolRequest(@NotNull Map<String, Object> input) {}

    private final JdbcTemplate jdbc;
    private final AgentRegistryService agents;
    private final AgentToolRegistryService tools;
    private final AgentOrchestrator orchestrator;
    private final AgentMemoryService memory;
    private final AgentToolInvocationService invocation;

    public AgentRegistryController(JdbcTemplate jdbc, AgentRegistryService agents, AgentToolRegistryService tools,
            AgentOrchestrator orchestrator, AgentMemoryService memory,
            AgentToolInvocationService invocation) {
        this.jdbc = jdbc;
        this.agents = agents;
        this.tools = tools;
        this.orchestrator = orchestrator;
        this.memory = memory;
        this.invocation = invocation;
    }

    @GetMapping("/agent-registry")
    public Map<String, Object> listAgents() {
        return Map.of("data", agents.list());
    }

    @GetMapping("/agent-activity")
    public Map<String, Object> activity() {
        return Map.of("data", jdbc.queryForList("""
            SELECT a.agent_key, t.id AS task_id, t.task_type, t.status, t.created_at,
                t.started_at, t.finished_at, t.error_message
            FROM aic_agents a
            JOIN LATERAL (
                SELECT id, task_type, status, created_at, started_at, finished_at, error_message
                FROM aic_agent_tasks WHERE agent_key=a.agent_key
                ORDER BY CASE WHEN status IN ('RUNNING','QUEUED') THEN 0 ELSE 1 END, created_at DESC, id DESC
                LIMIT 1
            ) t ON TRUE
            """));
    }

    @GetMapping("/agent-registry/{agentKey}")
    public Map<String, Object> getAgent(@PathVariable String agentKey) {
        var agent = agents.get(agentKey);
        return Map.of("agent", agent,
            "availableTools", agent.enabled() && "ACTIVE".equals(agent.status()) && agent.workflowAvailable()
                ? tools.listAvailableForAgent(agentKey) : java.util.List.of());
    }

    @PostMapping("/agent-registry/{agentKey}/messages")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AgentOrchestrator.Submission submitMessage(@PathVariable String agentKey,
            @Valid @RequestBody SubmitMessageRequest request,
            @RequestHeader(value="Idempotency-Key", required=false) String idempotencyKey,
            Authentication authentication) {
        UUID correlationId = null;
        if (request.correlationId() != null && !request.correlationId().isBlank()) {
            try { correlationId = UUID.fromString(request.correlationId()); }
            catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Correlation ID must be a UUID");
            }
        }
        return orchestrator.submit(agentKey, request.input(), idempotencyKey, correlationId,
            request.priority() == null ? 0 : request.priority(), authentication.getName());
    }

    @GetMapping("/agent-messages/{messageId}")
    public Map<String, Object> getMessage(@PathVariable UUID messageId) {
        try {
            return Map.of("data", jdbc.queryForMap("""
                SELECT id, schema_version, correlation_id, sender_type, sender_key,
                    recipient_agent_key, payload_json::text AS payload_json, task_id,
                    status, created_at, processed_at, error_message
                FROM aic_agent_messages WHERE id=?
                """, messageId));
        } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent message not found");
        }
    }

    @GetMapping("/agent-registry/{agentKey}/memory")
    public Map<String, Object> searchMemory(@PathVariable String agentKey,
            @RequestParam String query, @RequestParam(required=false) String memoryType,
            @RequestParam(defaultValue="10") int limit) {
        return Map.of("data", memory.search(agentKey, query, memoryType, limit));
    }

    @PostMapping("/agent-registry/{agentKey}/memory")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> storeMemory(@PathVariable String agentKey,
            @Valid @RequestBody StoreMemoryRequest request, Authentication authentication) {
        OffsetDateTime expiresAt = null;
        if (request.expiresAt() != null && !request.expiresAt().isBlank()) {
            try { expiresAt = OffsetDateTime.parse(request.expiresAt()); }
            catch (RuntimeException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expiresAt must be an ISO-8601 offset timestamp");
            }
        }
        String visibility = request.visibility() == null ? "PRIVATE" : request.visibility();
        UUID id = memory.storeForOwner(agentKey, request.memoryType(),
            request.namespace() == null ? "default" : request.namespace(), visibility,
            request.summary(), request.content(), expiresAt, authentication.getName());
        return Map.of("memoryId", id, "status", "STORED");
    }

    @PostMapping("/agent-registry/{agentKey}/tools/{toolKey}")
    public Map<String, Object> invokeTool(@PathVariable String agentKey, @PathVariable String toolKey,
            @Valid @RequestBody InvokeToolRequest request) {
        return Map.of("result", invocation.invoke(agentKey, toolKey, request.input()));
    }
}
