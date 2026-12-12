package com.aic.core.agents.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class AgentMemoryService {
    private static final Logger log = LoggerFactory.getLogger(AgentMemoryService.class);
    private static final Set<String> MEMORY_TYPES = Set.of(
        "SHORT_TERM", "LONG_TERM", "OPPORTUNITY_RESEARCH",
        "STRATEGY_PERFORMANCE", "EXECUTION_HISTORY", "AGENT_SPECIFIC"
    );

    public record MemoryRecord(UUID id, String agentKey, String memoryType, String namespace,
        String visibility, String summary, Map<String, Object> content,
        OffsetDateTime createdAt, OffsetDateTime expiresAt) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final AgentRegistryService agents;

    public AgentMemoryService(JdbcTemplate jdbc, ObjectMapper mapper, AgentRegistryService agents) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.agents = agents;
    }

    @Transactional
    public UUID storePrivate(String agentKey, String memoryType, String namespace, String summary,
            Map<String, Object> content, OffsetDateTime expiresAt, String createdBy) {
        return store(agentKey, memoryType, namespace, "PRIVATE", summary, content, expiresAt, createdBy);
    }

    @Transactional
    public UUID storeForOwner(String agentKey, String memoryType, String namespace, String visibility,
            String summary, Map<String, Object> content, OffsetDateTime expiresAt, String owner) {
        return store(agentKey, memoryType, namespace, visibility, summary, content, expiresAt, owner);
    }

    private UUID store(String agentKey, String memoryType, String namespace, String visibility,
            String summary, Map<String, Object> content, OffsetDateTime expiresAt, String createdBy) {
        agents.requireActive(agentKey);
        if (!MEMORY_TYPES.contains(memoryType))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported agent memory category");
        if (!"PRIVATE".equals(visibility) && !"SHARED".equals(visibility))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory visibility must be PRIVATE or SHARED");
        if (summary == null || summary.isBlank() || summary.length() > 1000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory summary must contain 1-1000 characters");
        if (content == null || content.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory content cannot be empty");
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory expiration must be in the future");
        try {
            UUID id = UUID.randomUUID();
            jdbc.update("""
                INSERT INTO aic_agent_memories(id, agent_key, memory_type, namespace, visibility,
                    summary, content_json, created_by, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """, id, agentKey, memoryType, namespace == null || namespace.isBlank() ? "default" : namespace,
                visibility, summary, mapper.writeValueAsString(content), createdBy, expiresAt);
            return id;
        } catch (Exception ex) {
            if (ex instanceof ResponseStatusException responseStatus) throw responseStatus;
            throw new IllegalStateException("Unable to persist agent memory", ex);
        }
    }

    public List<MemoryRecord> search(String agentKey, String query, String memoryType, int requestedLimit) {
        AgentRegistryService.AgentDefinition agent = agents.requireActive(agentKey);
        if (query == null || query.isBlank() || query.length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory search query must contain 1-500 characters");
        int limit = Math.max(1, Math.min(requestedLimit, 50));
        boolean sharedAllowed = grants(agent).contains("MEMORY_READ_SHARED");
        return jdbc.query("""
            SELECT id, agent_key, memory_type, namespace, visibility, summary,
                content_json::text AS content_json, created_at, expires_at
            FROM aic_agent_memories
            WHERE (agent_key = ? OR (visibility = 'SHARED' AND ? = TRUE))
              AND (expires_at IS NULL OR expires_at > now())
              AND (? = '' OR memory_type = ?)
              AND search_vector @@ websearch_to_tsquery('simple', ?)
            ORDER BY ts_rank(search_vector, websearch_to_tsquery('simple', ?)) DESC, created_at DESC
            LIMIT ?
            """, (rs, row) -> new MemoryRecord(
                rs.getObject("id", UUID.class), rs.getString("agent_key"), rs.getString("memory_type"),
                rs.getString("namespace"), rs.getString("visibility"), rs.getString("summary"),
                readContent(rs.getString("content_json")),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class)
            ), agentKey, sharedAllowed, memoryType == null ? "" : memoryType,
                memoryType == null ? "" : memoryType, query, query, limit);
    }

    @Scheduled(cron = "${aic.memory.cleanup-cron:0 0 0 * * *}")
    @Transactional
    public int deleteExpiredMemories() {
        int deleted = jdbc.update("DELETE FROM aic_agent_memories WHERE expires_at IS NOT NULL AND expires_at <= now()");
        if (deleted > 0) log.info("Expired {} agent memory record(s)", deleted);
        return deleted;
    }

    private Map<String, Object> readContent(String json) {
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid persisted agent memory JSON", ex);
        }
    }

    private Set<String> grants(AgentRegistryService.AgentDefinition agent) {
        Object value = agent.permissionProfile().get("grants");
        if (!(value instanceof List<?> list)) return Set.of();
        return list.stream().map(String::valueOf).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
