package com.aic.core.agents.api;

import com.aic.core.agents.application.AgentTaskService;
import com.aic.core.agents.application.AgentTaskLeaseService;
import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AgentTaskController {
    public record CreateMissionRequest(@NotBlank @Size(max=240) String title,
        @NotBlank @Size(min=10,max=12000) String description,
        @Min(0) @Max(100) Integer priority) {}
    private final JdbcTemplate jdbc;
    private final AgentTaskService taskService;
    private final AgentTaskLeaseService leases;
    private final AuditService audit;
    public AgentTaskController(JdbcTemplate jdbc, AgentTaskService taskService,
            AgentTaskLeaseService leases, AuditService audit) {
        this.jdbc = jdbc; this.taskService = taskService;
        this.leases = leases; this.audit = audit;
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
        int priority = request.priority() == null ? 0 : request.priority();
        input.put("priority", priority);
        UUID taskId = taskService.createMissionAndTask(request.title(), "PLAN_MISSION", "CEO_PLANNER",
            input, key, priority);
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
        return Map.of("data", jdbc.queryForList("""
            SELECT id,mission_id,agent_key,task_type,status,priority,claimed_by,lease_expires_at,
                failure_classification,error_message,attempt_count,max_attempts,created_at,started_at,finished_at
            FROM aic_agent_tasks ORDER BY created_at DESC LIMIT ? OFFSET ?
            """, safeSize, safePage*safeSize),
            "pagination", Map.of("page", safePage, "pageSize", safeSize, "totalItems", total == null ? 0 : total));
    }

    @GetMapping("/tasks/dead-letters")
    public Map<String,Object> deadLetters() {
        return Map.of("data", jdbc.queryForList("""
            SELECT d.task_id, d.failure_classification, d.reason, d.attempts_exhausted,
                d.failed_at, t.agent_key, t.task_type, t.priority
            FROM aic_task_dead_letters d
            JOIN aic_agent_tasks t ON t.id = d.task_id
            WHERE d.resolved_at IS NULL
            ORDER BY d.failed_at DESC
            LIMIT 100
            """));
    }

    @GetMapping("/tasks/{id}/attempts")
    public Map<String,Object> attempts(@PathVariable UUID id) {
        if (jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE id=?", Integer.class, id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        return Map.of("data", jdbc.queryForList("""
            SELECT attempt_number, worker_id, status, started_at, last_heartbeat_at,
                lease_expires_at, finished_at, failure_classification, error_message
            FROM aic_task_attempts WHERE task_id=? ORDER BY attempt_number
            """, id));
    }

    @PostMapping("/tasks/{id}/cancel")
    @Transactional
    public Map<String,Object> cancelTask(@PathVariable UUID id, Authentication authentication) {
        String actor = authentication.getName();
        if (!leases.cancel(id, actor)) {
            if (jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE id=?", Integer.class, id) == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Task is already terminal and cannot be cancelled");
        }
        audit.record(actor, "TASK_CANCELLED", "TASK", id, Map.of());
        return Map.of("taskId", id, "status", "CANCELLED");
    }

    @PostMapping("/tasks/{id}/retry")
    @Transactional
    public Map<String,Object> retryDeadLetter(@PathVariable UUID id, Authentication authentication) {
        String actor = authentication.getName();
        if (!leases.retryDeadLetter(id, actor))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Task is not an unresolved dead letter");
        audit.record(actor, "TASK_DLQ_RETRIED", "TASK", id, Map.of());
        return Map.of("taskId", id, "status", "QUEUED");
    }

    @GetMapping("/tasks/{id}")
    public Map<String,Object> task(@PathVariable UUID id) {
        try { return jdbc.queryForMap("SELECT * FROM aic_agent_tasks WHERE id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"); }
    }
}
