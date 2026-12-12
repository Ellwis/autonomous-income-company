package com.aic.core.agents.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AgentToolRegistryService {
    public record ToolDefinition(String toolKey, String name, String description,
        Map<String, Object> inputSchema, Map<String, Object> outputSchema,
        List<String> requiredPermissions, int timeoutSeconds, String riskLevel,
        String availabilityStatus, String executorKey) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final AgentRegistryService agents;

    public AgentToolRegistryService(JdbcTemplate jdbc, ObjectMapper mapper, AgentRegistryService agents) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.agents = agents;
    }

    public List<ToolDefinition> listAvailableForAgent(String agentKey) {
        AgentRegistryService.AgentDefinition agent = agents.requireActive(agentKey);
        Set<String> allowlist = Set.copyOf(agent.toolAllowlist());
        Set<String> grants = grants(agent);
        return jdbc.query("""
            SELECT tool_key,name,description,input_schema_json::text,output_schema_json::text,
                required_permissions_json::text,timeout_seconds,risk_level,availability_status,executor_key
            FROM aic_tools WHERE availability_status='AVAILABLE' ORDER BY tool_key
            """, (rs, row) -> mapTool(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getInt(7), rs.getString(8), rs.getString(9), rs.getString(10)
            )).stream()
            .filter(tool -> allowlist.contains(tool.toolKey()))
            .filter(tool -> grants.containsAll(tool.requiredPermissions()))
            .filter(tool -> riskAllowed(tool.riskLevel(), String.valueOf(agent.permissionProfile().getOrDefault("riskCeiling", "LOW"))))
            .toList();
    }

    public ToolDefinition requireAllowed(String agentKey, String toolKey) {
        return listAvailableForAgent(agentKey).stream()
            .filter(tool -> tool.toolKey().equals(toolKey))
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Agent is not permitted to invoke this tool"));
    }

    private ToolDefinition mapTool(String key, String name, String description, String input,
            String output, String permissions, int timeout, String risk, String availability, String executor) {
        try {
            return new ToolDefinition(key, name, description,
                mapper.readValue(input, new TypeReference<>() {}),
                mapper.readValue(output, new TypeReference<>() {}),
                mapper.readValue(permissions, new TypeReference<>() {}),
                timeout, risk, availability, executor);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid tool definition: " + key, ex);
        }
    }

    private Set<String> grants(AgentRegistryService.AgentDefinition agent) {
        Object value = agent.permissionProfile().get("grants");
        if (!(value instanceof List<?> list)) return Set.of();
        return list.stream().map(String::valueOf).collect(Collectors.toUnmodifiableSet());
    }

    private boolean riskAllowed(String risk, String ceiling) {
        return riskRank(risk) <= riskRank(ceiling);
    }

    private int riskRank(String risk) {
        return switch (risk) {
            case "LOW" -> 0;
            case "MEDIUM" -> 1;
            case "HIGH" -> 2;
            case "CRITICAL" -> 3;
            default -> 4;
        };
    }
}
