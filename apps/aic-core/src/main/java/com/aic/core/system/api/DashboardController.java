package com.aic.core.system.api;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {
    private final JdbcTemplate jdbc;
    public DashboardController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/overview")
    public Map<String,Object> overview() {
        Integer agents = jdbc.queryForObject("SELECT count(*) FROM aic_agents WHERE enabled=true", Integer.class);
        Integer activeProjects = jdbc.queryForObject("SELECT count(*) FROM aic_projects WHERE status='ACTIVE'", Integer.class);
        Integer pendingTasks = jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE status IN ('QUEUED','RUNNING')", Integer.class);
        Integer pendingApprovals = jdbc.queryForObject("SELECT count(*) FROM aic_approvals WHERE status='PENDING'", Integer.class);
        Integer opportunities = jdbc.queryForObject("SELECT count(*) FROM aic_opportunities", Integer.class);
        Integer verified = jdbc.queryForObject("SELECT count(*) FROM aic_opportunities WHERE status IN ('VERIFIED','TESTED','APPROVAL_PENDING','APPROVED','ACTIVE')", Integer.class);
        var income = jdbc.queryForList("""
            SELECT currency, COALESCE(SUM(amount) FILTER (WHERE status IN ('RECEIVED','WALLET_RECEIVED')),0) AS received,
              COALESCE(SUM(amount) FILTER (WHERE status='ESTIMATED'),0) AS estimated
            FROM aic_income_records GROUP BY currency ORDER BY currency
            """);
        var expenses = jdbc.queryForList("SELECT currency, COALESCE(SUM(amount),0) AS total FROM aic_expense_records GROUP BY currency ORDER BY currency");
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("mode", "DEMO");
        result.put("executionEnabled", false);
        result.put("activeAgents", agents == null ? 0 : agents);
        result.put("activeProjects", activeProjects == null ? 0 : activeProjects);
        result.put("pendingTasks", pendingTasks == null ? 0 : pendingTasks);
        result.put("pendingApprovals", pendingApprovals == null ? 0 : pendingApprovals);
        result.put("opportunities", opportunities == null ? 0 : opportunities);
        result.put("verifiedOpportunities", verified == null ? 0 : verified);
        result.put("incomeByCurrency", income);
        result.put("expensesByCurrency", expenses);
        result.put("lastUpdated", java.time.Instant.now().toString());
        return result;
    }

    @GetMapping("/activity")
    public Map<String,Object> activity() {
        return Map.of(
            "tasks", jdbc.queryForList("SELECT id,task_type,status,created_at,finished_at FROM aic_agent_tasks ORDER BY created_at DESC LIMIT 20"),
            "opportunities", jdbc.queryForList("SELECT id,title,status,created_at FROM aic_opportunities ORDER BY created_at DESC LIMIT 20"),
            "projects", jdbc.queryForList("SELECT id,title,status,updated_at FROM aic_projects ORDER BY updated_at DESC LIMIT 20")
        );
    }
}
