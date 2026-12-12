package com.aic.core.system.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    public AuditService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc; this.objectMapper = objectMapper;
    }
    public void record(String actor, String action, String resourceType, UUID resourceId, Map<String, ?> details) {
        try {
            jdbc.update("INSERT INTO aic_audit_log(actor, action, resource_type, resource_id, detail_json) VALUES (?, ?, ?, ?, ?::jsonb)",
                actor == null ? "system" : actor, action, resourceType, resourceId,
                objectMapper.writeValueAsString(details == null ? Map.of() : details));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize audit details", ex);
        }
    }
}
