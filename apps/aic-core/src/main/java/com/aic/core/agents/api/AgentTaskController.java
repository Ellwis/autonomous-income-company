package com.aic.core.agents.api;

import com.aic.core.agents.application.AgentTaskService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AgentTaskController {
    public record CreateMissionRequest(@NotBlank @Size(max=240) String title,
        @NotBlank @Size(min=10,max=12000) String description) {}
    private final JdbcTemplate jdbc;
    private final AgentTaskService taskService;
    public AgentTaskController(JdbcTemplate jdbc, AgentTaskService taskService) {
        this.jdbc = jdbc; this.taskService = taskService;
    }

    @GetMapping("/agents")
    public Map<String,Object> agents() {
        return Map.of("data", jdbc.queryForList("SELECT agent_key,name,department,role_description,enabled,mode,created_at FROM aic_agents ORDER BY department,name"));
    }

    @GetMapping("/missions")
    public Map<String,Object> missions() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_missions ORDER BY created_at DESC LIMIT 100"));
    }

    @PostMapping("/missions")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> createMission(@Valid @RequestBody CreateMissionRequest request,
                                            @RequestHeader(value="Idempotency-Key", required=false) String key) {
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("title", request.title());
        input.put("description", request.description());
        input.put("missionDescription", request.description());
        input.put("missionType", "OWNER_GOAL");
        UUID taskId = taskService.createMissionAndTask(request.title(), "PLAN_MISSION", "CEO_PLANNER",
            input, key == null || key.isBlank() ? "mission:" + UUID.randomUUID() : key);
        Map<String,Object> task = jdbc.queryForMap("SELECT mission_id FROM aic_agent_tasks WHERE id=?", taskId);
        UUID missionId = (UUID) task.get("mission_id");
        return Map.of("mission", jdbc.queryForMap("SELECT * FROM aic_missions WHERE id=?", missionId),
            "taskId", taskId, "status", "QUEUED");
    }

    @GetMapping("/tasks")
    public Map<String,Object> tasks(@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="30") int size) {
        int safeSize = Math.min(100, Math.max(1, size));
        int safePage = Math.max(0, page);
        Integer total = jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks", Integer.class);
        return Map.of("data", jdbc.queryForList("SELECT id,mission_id,agent_key,task_type,status,error_message,attempt_count,max_attempts,created_at,started_at,finished_at FROM aic_agent_tasks ORDER BY created_at DESC LIMIT ? OFFSET ?", safeSize, safePage*safeSize),
            "pagination", Map.of("page", safePage, "pageSize", safeSize, "totalItems", total == null ? 0 : total));
    }

    @GetMapping("/tasks/{id}")
    public Map<String,Object> task(@PathVariable UUID id) {
        try { return jdbc.queryForMap("SELECT * FROM aic_agent_tasks WHERE id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"); }
    }
}
