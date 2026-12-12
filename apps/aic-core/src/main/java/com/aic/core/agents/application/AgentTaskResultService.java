package com.aic.core.agents.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentTaskResultService {
    private final AgentTaskLeaseService leases;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AgentTaskResultService(AgentTaskLeaseService leases, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.leases = leases;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public boolean complete(UUID taskId, String workerId, String taskType,
            Map<String, Object> input, Map<String, Object> result) throws Exception {
        String resultJson = mapper.writeValueAsString(result);
        if (!leases.complete(taskId, workerId, resultJson)) return false;

        if (input.get("opportunityId") != null) {
            UUID opportunityId = UUID.fromString(String.valueOf(input.get("opportunityId")));
            if ("ANALYZE_OPPORTUNITY".equals(taskType)) {
                Map<String, Object> analysis = (Map<String, Object>) result.get("analysis");
                if (analysis == null) throw new IllegalStateException("Analysis response is missing its analysis object");
                jdbc.update("""
                    UPDATE aic_opportunities SET analysis_json=?::jsonb, fit_score=?, risk_score=?, estimated_hours=?,
                        status='ANALYZED', updated_at=now() WHERE id=?
                    """, mapper.writeValueAsString(analysis), analysis.get("fitScore"), analysis.get("riskScore"),
                    analysis.get("estimatedHours"), opportunityId);
            } else if ("DRAFT_PROPOSAL".equals(taskType)) {
                jdbc.update("""
                    UPDATE aic_opportunities SET proposal_draft=?, status='PROPOSAL_DRAFT', updated_at=now()
                    WHERE id=?
                    """, result.get("proposal"), opportunityId);
            }
        }

        if (input.get("messageId") != null) {
            jdbc.update("""
                UPDATE aic_agent_messages
                SET status='SUCCEEDED', processed_at=now(), error_message=NULL
                WHERE id=? AND status='PROCESSING'
                """, UUID.fromString(String.valueOf(input.get("messageId"))));
        }

        jdbc.update("""
            UPDATE aic_missions
            SET status=CASE WHEN EXISTS (
                SELECT 1 FROM aic_agent_tasks t
                WHERE t.mission_id=aic_missions.id AND t.status IN ('QUEUED','RUNNING')
            ) THEN 'RUNNING' ELSE 'COMPLETED' END,
            completed_at=CASE WHEN EXISTS (
                SELECT 1 FROM aic_agent_tasks t
                WHERE t.mission_id=aic_missions.id AND t.status IN ('QUEUED','RUNNING')
            ) THEN NULL ELSE now() END
            WHERE id=(SELECT mission_id FROM aic_agent_tasks WHERE id=?)
            """, taskId);
        return true;
    }
}
