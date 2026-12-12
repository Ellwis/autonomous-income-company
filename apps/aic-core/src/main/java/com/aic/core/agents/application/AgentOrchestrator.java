package com.aic.core.agents.application;

import com.aic.core.system.application.AuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AgentOrchestrator {
    public record Submission(UUID messageId, UUID taskId, UUID correlationId,
        String agentKey, String status, boolean duplicate) {}

    private final AgentRegistryService registry;
    private final AgentSchemaValidator validator;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final AuditService audit;

    public AgentOrchestrator(AgentRegistryService registry, AgentSchemaValidator validator,
            JdbcTemplate jdbc, ObjectMapper mapper, AuditService audit) {
        this.registry = registry;
        this.validator = validator;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional
    public Submission submit(String agentKey, Map<String, Object> input, String idempotencyKey,
            UUID correlationId, int priority, String sender) {
        if (priority < 0 || priority > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task priority must be between 0 and 100");
        AgentRegistryService.AgentDefinition agent = registry.requireActive(agentKey);
        Map<String, Object> safeInput = input == null ? Map.of() : input;
        validator.validate(agent.inputSchema(), safeInput);

        try {
            String payloadJson = mapper.writeValueAsString(safeInput);
            if (payloadJson.getBytes(StandardCharsets.UTF_8).length > agent.maxTokensPerExecution() * 4L) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Agent input exceeded its configured execution budget");
            }
            String payloadHash = sha256(agentKey + "|" + payloadJson);
            String effectiveKey = idempotencyKey == null || idempotencyKey.isBlank()
                ? "agent-auto:" + payloadHash : idempotencyKey;
            if (effectiveKey.length() > 200)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency key must not exceed 200 characters");

            List<Map<String, Object>> existing = jdbc.queryForList("""
                SELECT id, recipient_agent_key, payload_json::text AS payload_json, task_id, correlation_id, status
                FROM aic_agent_messages WHERE idempotency_key=?
                """, effectiveKey);
            if (!existing.isEmpty()) {
                Map<String, Object> row = existing.getFirst();
                if (!agentKey.equals(row.get("recipient_agent_key")) ||
                        !sameJson(payloadJson, String.valueOf(row.get("payload_json")))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Idempotency key was already used with a different agent message");
                }
                return new Submission((UUID) row.get("id"), (UUID) row.get("task_id"),
                    (UUID) row.get("correlation_id"), agentKey, String.valueOf(row.get("status")), true);
            }

            UUID messageId = UUID.randomUUID();
            UUID correlation = correlationId == null ? UUID.randomUUID() : correlationId;
            int messageInserted = jdbc.update("""
                INSERT INTO aic_agent_messages(id, schema_version, correlation_id, sender_type, sender_key,
                    recipient_agent_key, payload_json, idempotency_key, status)
                VALUES (?, '1.0', ?, 'OWNER', ?, ?, ?::jsonb, ?, 'QUEUED')
                ON CONFLICT (idempotency_key) DO NOTHING
                """, messageId, correlation, sender, agentKey, payloadJson, effectiveKey);
            if (messageInserted == 0) {
                var winner = jdbc.queryForMap("""
                    SELECT id, recipient_agent_key, payload_json::text AS payload_json, task_id, correlation_id, status
                    FROM aic_agent_messages WHERE idempotency_key=?
                    """, effectiveKey);
                if (!agentKey.equals(winner.get("recipient_agent_key")) ||
                        !sameJson(payloadJson, String.valueOf(winner.get("payload_json")))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Idempotency key was already used with a different agent message");
                }
                return new Submission((UUID) winner.get("id"), (UUID) winner.get("task_id"),
                    (UUID) winner.get("correlation_id"), agentKey, String.valueOf(winner.get("status")), true);
            }

            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("schemaVersion", "1.0");
            envelope.put("messageId", messageId.toString());
            envelope.put("correlationId", correlation.toString());
            envelope.put("agentKey", agent.agentKey());
            envelope.put("agentVersion", agent.version());
            envelope.put("workflowKey", agent.workflowKey());
            envelope.put("config", agent.config());
            envelope.put("executionLimits", Map.of(
                "timeoutSeconds", agent.timeoutSeconds(),
                "maxTokensPerExecution", agent.maxTokensPerExecution(),
                "maxConcurrentExecutions", agent.maxConcurrentExecutions()
            ));
            envelope.put("input", safeInput);
            String envelopeJson = mapper.writeValueAsString(envelope);
            UUID taskId = UUID.randomUUID();
            String taskIdempotencyKey = "am:" + sha256(effectiveKey);
            jdbc.update("""
                INSERT INTO aic_agent_tasks(id, agent_key, task_type, status, input_json,
                    idempotency_key, request_hash, priority, max_attempts, timeout_seconds)
                VALUES (?, ?, 'EXECUTE_AGENT', 'QUEUED', ?::jsonb, ?, ?, ?, 3, ?)
                """, taskId, agentKey, envelopeJson, taskIdempotencyKey, sha256(envelopeJson),
                priority, agent.timeoutSeconds());
            jdbc.update("UPDATE aic_agent_messages SET task_id=? WHERE id=?", taskId, messageId);
            audit.record(sender, "AGENT_MESSAGE_QUEUED", "AGENT_MESSAGE", messageId,
                Map.of("agentKey", agentKey, "taskId", taskId.toString(), "correlationId", correlation.toString()));
            return new Submission(messageId, taskId, correlation, agentKey, "QUEUED", false);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to enqueue structured agent message", ex);
        }
    }

    private boolean sameJson(String first, String second) {
        try {
            return mapper.readTree(first).equals(mapper.readTree(second));
        } catch (Exception ex) {
            return false;
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
