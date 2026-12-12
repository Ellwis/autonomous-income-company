package com.aic.core.agents.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class AgentRegistryService {
    public record AgentDefinition(
        String agentKey, String name, String department, String roleDescription,
        boolean enabled, String status, int version, String workflowKey,
        Map<String, Object> config, Map<String, Object> inputSchema,
        Map<String, Object> outputSchema, List<String> toolAllowlist,
        Map<String, Object> permissionProfile, int timeoutSeconds,
        int maxConcurrentExecutions, int maxTokensPerExecution, String modelTier,
        boolean workflowAvailable
    ) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AgentRegistryService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public List<AgentDefinition> list() {
        return jdbc.query("""
            SELECT a.agent_key,a.name,a.department,a.role_description,a.enabled,a.status,a.agent_version,a.workflow_key,
                config_json::text,input_schema_json::text,output_schema_json::text,
                tool_allowlist_json::text,permission_profile_json::text,timeout_seconds,
                max_concurrent_executions,max_tokens_per_execution,model_tier,
                COALESCE(w.status='ACTIVE', FALSE) AS workflow_available
            FROM aic_agents a LEFT JOIN aic_agent_workflows w ON w.workflow_key=a.workflow_key
            ORDER BY department,name
            """, (rs, row) -> mapRow(
                rs.getString("agent_key"), rs.getString("name"), rs.getString("department"),
                rs.getString("role_description"), rs.getBoolean("enabled"), rs.getString("status"),
                rs.getInt("agent_version"), rs.getString("workflow_key"), rs.getString("config_json"),
                rs.getString("input_schema_json"), rs.getString("output_schema_json"),
                rs.getString("tool_allowlist_json"), rs.getString("permission_profile_json"),
                rs.getInt("timeout_seconds"), rs.getInt("max_concurrent_executions"),
                rs.getInt("max_tokens_per_execution"), rs.getString("model_tier"),
                rs.getBoolean("workflow_available")
            ));
    }

    public AgentDefinition get(String agentKey) {
        List<AgentDefinition> rows = jdbc.query("""
            SELECT a.agent_key,a.name,a.department,a.role_description,a.enabled,a.status,a.agent_version,a.workflow_key,
                config_json::text,input_schema_json::text,output_schema_json::text,
                tool_allowlist_json::text,permission_profile_json::text,timeout_seconds,
                max_concurrent_executions,max_tokens_per_execution,model_tier,
                COALESCE(w.status='ACTIVE', FALSE) AS workflow_available
            FROM aic_agents a LEFT JOIN aic_agent_workflows w ON w.workflow_key=a.workflow_key
            WHERE a.agent_key=?
            """, (rs, row) -> mapRow(
                rs.getString("agent_key"), rs.getString("name"), rs.getString("department"),
                rs.getString("role_description"), rs.getBoolean("enabled"), rs.getString("status"),
                rs.getInt("agent_version"), rs.getString("workflow_key"), rs.getString("config_json"),
                rs.getString("input_schema_json"), rs.getString("output_schema_json"),
                rs.getString("tool_allowlist_json"), rs.getString("permission_profile_json"),
                rs.getInt("timeout_seconds"), rs.getInt("max_concurrent_executions"),
                rs.getInt("max_tokens_per_execution"), rs.getString("model_tier"),
                rs.getBoolean("workflow_available")
            ), agentKey);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent not found");
        return rows.getFirst();
    }

    public AgentDefinition requireActive(String agentKey) {
        AgentDefinition agent = get(agentKey);
        if (!agent.enabled() || !"ACTIVE".equals(agent.status()) || !agent.workflowAvailable()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Agent or its workflow is not enabled for execution");
        }
        return agent;
    }

    private AgentDefinition mapRow(String key, String name, String department, String role,
            boolean enabled, String status, int version, String workflow, String config,
            String inputSchema, String outputSchema, String tools, String permissions,
            int timeout, int concurrency, int maxTokens, String modelTier, boolean workflowAvailable) {
        try {
            Map<String,Object> effectiveConfig = jsonMap(config);
            var profiles = jdbc.queryForList("SELECT profile_version,guidance_json::text AS guidance_json FROM aic_agent_behavior_profiles WHERE agent_key=?", key);
            if (!profiles.isEmpty()) {
                Map<String,Object> learning = jsonMap(String.valueOf(profiles.getFirst().get("guidance_json")));
                learning.put("profileVersion", ((Number) profiles.getFirst().get("profile_version")).intValue());
                effectiveConfig.put("learningProfile", learning);
            }
            return new AgentDefinition(key, name, department, role, enabled, status, version, workflow,
                effectiveConfig, jsonMap(inputSchema), jsonMap(outputSchema),
                mapper.readValue(tools, new TypeReference<>() {}),
                jsonMap(permissions), timeout, concurrency, maxTokens, modelTier, workflowAvailable);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid persisted agent definition: " + key, ex);
        }
    }

    private Map<String, Object> jsonMap(String value) throws Exception {
        return mapper.readValue(value, new TypeReference<>() {});
    }
}
