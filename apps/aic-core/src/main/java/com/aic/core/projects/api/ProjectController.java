package com.aic.core.projects.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {
    public record CreateProject(@NotBlank @Size(max=200) String clientName,
        @NotBlank @Size(max=300) String title, String description,
        BigDecimal contractAmount, @Size(min=3,max=8) String currency, String dueDate) {}
    public record CreateWorkItem(@NotBlank @Size(max=300) String title, String description,
        @Size(max=24) String priority, BigDecimal estimatedHours, String dueDate) {}
    public record UpdateWorkItem(@Size(max=24) String status, BigDecimal actualHours) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    public ProjectController(JdbcTemplate jdbc, AuditService audit) { this.jdbc = jdbc; this.audit = audit; }

    @GetMapping
    public Map<String,Object> list() {
        return Map.of("data", jdbc.queryForList("""
            SELECT p.*, (SELECT count(*) FROM aic_project_tasks t WHERE t.project_id=p.id) AS task_count,
              (SELECT count(*) FROM aic_project_tasks t WHERE t.project_id=p.id AND t.status='DONE') AS completed_task_count
            FROM aic_projects p ORDER BY p.created_at DESC LIMIT 200
            """));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@Valid @RequestBody CreateProject request, Authentication auth) {
        UUID id = UUID.randomUUID();
        LocalDate dueDate = request.dueDate() == null || request.dueDate().isBlank() ? null : LocalDate.parse(request.dueDate());
        jdbc.update("""
            INSERT INTO aic_projects(id,client_name,title,description,contract_amount,currency,status,due_date)
            VALUES (?,?,?,?,?,?,'PLANNING',?)
            """, id, request.clientName().trim(), request.title().trim(), request.description(),
            request.contractAmount() == null ? BigDecimal.ZERO : request.contractAmount(),
            request.currency() == null ? "USD" : request.currency().toUpperCase(), dueDate);
        audit.record(auth.getName(), "PROJECT_CREATED", "PROJECT", id, Map.of());
        return get(id);
    }

    @GetMapping("/{id}")
    public Map<String,Object> get(@PathVariable UUID id) {
        try {
            var project = jdbc.queryForMap("SELECT * FROM aic_projects WHERE id=?", id);
            project.put("tasks", jdbc.queryForList("SELECT * FROM aic_project_tasks WHERE project_id=? ORDER BY created_at", id));
            return project;
        } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        }
    }

    @PostMapping("/{id}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addTask(@PathVariable UUID id, @Valid @RequestBody CreateWorkItem request, Authentication auth) {
        get(id);
        UUID taskId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_project_tasks(id,project_id,title,description,priority,estimated_hours,due_date)
            VALUES (?,?,?,?,?,?,?)
            """, taskId, id, request.title().trim(), request.description(),
            request.priority() == null ? "NORMAL" : request.priority().toUpperCase(),
            request.estimatedHours(),
            request.dueDate() == null || request.dueDate().isBlank() ? null : LocalDate.parse(request.dueDate()));
        audit.record(auth.getName(), "PROJECT_TASK_CREATED", "PROJECT_TASK", taskId, Map.of("projectId", id.toString()));
        return jdbc.queryForMap("SELECT * FROM aic_project_tasks WHERE id=?", taskId);
    }

    @PatchMapping("/{projectId}/tasks/{taskId}")
    public Map<String,Object> updateTask(@PathVariable UUID projectId, @PathVariable UUID taskId,
                                          @RequestBody UpdateWorkItem request, Authentication auth) {
        get(projectId);
        var existing = jdbc.query("SELECT id FROM aic_project_tasks WHERE id=? AND project_id=?", (rs, row) -> rs.getObject(1), taskId, projectId);
        if (existing.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project task not found");
        if (request.status() != null) {
            String status = request.status().toUpperCase();
            if (!java.util.Set.of("TODO","IN_PROGRESS","REVIEW","DONE","BLOCKED").contains(status))
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid project task status");
            jdbc.update("UPDATE aic_project_tasks SET status=?, completed_at=CASE WHEN ?='DONE' THEN now() ELSE NULL END WHERE id=?",
                status, status, taskId);
        }
        if (request.actualHours() != null) {
            if (request.actualHours().signum() < 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "actualHours cannot be negative");
            jdbc.update("UPDATE aic_project_tasks SET actual_hours=? WHERE id=?", request.actualHours(), taskId);
        }
        audit.record(auth.getName(), "PROJECT_TASK_UPDATED", "PROJECT_TASK", taskId, Map.of("projectId", projectId.toString()));
        return jdbc.queryForMap("SELECT * FROM aic_project_tasks WHERE id=?", taskId);
    }

    @PatchMapping("/{id}/status")
    public Map<String,Object> updateStatus(@PathVariable UUID id, @RequestBody Map<String,String> request, Authentication auth) {
        String status = request.getOrDefault("status", "").toUpperCase();
        if (!java.util.Set.of("PLANNING","ACTIVE","ON_HOLD","DELIVERED","CANCELLED").contains(status))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid project status");
        int changed = jdbc.update("UPDATE aic_projects SET status=?, updated_at=now() WHERE id=?", status, id);
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        audit.record(auth.getName(), "PROJECT_STATUS_CHANGED", "PROJECT", id, Map.of("status", status));
        return get(id);
    }
}
