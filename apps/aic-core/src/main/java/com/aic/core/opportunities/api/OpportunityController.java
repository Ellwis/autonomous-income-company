package com.aic.core.opportunities.api;

import com.aic.core.agents.application.AgentTaskService;
import com.aic.core.system.application.AuditService;
import com.aic.core.notifications.application.NotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/opportunities")
public class OpportunityController {
    public record CreateOpportunityRequest(
        @NotBlank @Size(max=300) String title,
        @NotBlank @Size(min=20,max=20000) String description,
        @Size(max=120) String sourceName,
        @Size(max=2000) String sourceUrl,
        @Size(max=80) String category,
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        @Size(min=3,max=8) String currency
    ) {}
    public record NotesRequest(@Size(max=5000) String notes) {}
    public record ApprovalRequest(@NotBlank @Size(max=1000) String reason) {}
    public record ConvertRequest(@NotBlank @Size(max=200) String clientName, String dueDate) {}

    private final JdbcTemplate jdbc;
    private final AgentTaskService tasks;
    private final AuditService audit;
    private final NotificationService notifications;

    public OpportunityController(JdbcTemplate jdbc, AgentTaskService tasks, AuditService audit,
                                 NotificationService notifications) {
        this.jdbc = jdbc; this.tasks = tasks; this.audit = audit; this.notifications = notifications;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(@Valid @RequestBody CreateOpportunityRequest request, Authentication auth) {
        if (request.budgetMin() != null && request.budgetMax() != null && request.budgetMin().compareTo(request.budgetMax()) > 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "budgetMin must not exceed budgetMax");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_opportunities(id,title,description,source_name,source_url,category,currency,budget_min,budget_max,status)
            VALUES (?,?,?,?,?,?,?,?,?,'DISCOVERED')
            """, id, request.title().trim(), request.description().trim(),
            request.sourceName() == null || request.sourceName().isBlank() ? "MANUAL" : request.sourceName().trim(),
            request.sourceUrl(), request.category() == null ? "SOFTWARE_DEVELOPMENT" : request.category(),
            request.currency() == null ? "USD" : request.currency().toUpperCase(),
            request.budgetMin(), request.budgetMax());
        audit.record(auth.getName(), "OPPORTUNITY_CREATED", "OPPORTUNITY", id, Map.of("sourceName",
            request.sourceName() == null ? "MANUAL" : request.sourceName()));
        return get(id);
    }

    @GetMapping
    public Map<String,Object> list(@RequestParam(defaultValue="0") int page,
                                   @RequestParam(defaultValue="20") int size,
                                   @RequestParam(required=false) String status,
                                   @RequestParam(required=false) String category) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        var sql = new StringBuilder("SELECT * FROM aic_opportunities WHERE 1=1");
        var args = new ArrayList<Object>();
        if (status != null && !status.isBlank()) { sql.append(" AND status=?"); args.add(status.toUpperCase()); }
        if (category != null && !category.isBlank()) { sql.append(" AND category=?"); args.add(category); }
        var countSql = sql.toString().replace("SELECT *", "SELECT count(*)");
        Integer total = jdbc.queryForObject(countSql, Integer.class, args.toArray());
        sql.append(" ORDER BY created_at DESC LIMIT ? OFFSET ?");
        args.add(safeSize); args.add(safePage * safeSize);
        return Map.of("data", jdbc.queryForList(sql.toString(), args.toArray()),
            "pagination", Map.of("page", safePage, "pageSize", safeSize, "totalItems", total == null ? 0 : total));
    }

    @GetMapping("/{id}")
    public Map<String,Object> get(@PathVariable UUID id) {
        try { return jdbc.queryForMap("SELECT * FROM aic_opportunities WHERE id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found");
        }
    }

    @PostMapping("/{id}/analyze")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> analyze(@PathVariable UUID id, @RequestHeader(value="Idempotency-Key", required=false) String key,
                                     Authentication auth) {
        Map<String,Object> opportunity = get(id);
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("opportunityId", id.toString());
        input.put("title", opportunity.get("title"));
        input.put("description", opportunity.get("description"));
        input.put("budgetMin", opportunity.get("budget_min"));
        input.put("budgetMax", opportunity.get("budget_max"));
        input.put("currency", opportunity.get("currency"));
        input.put("sourceName", opportunity.get("source_name"));
        input.put("skills", java.util.List.of());
        UUID taskId = tasks.createMissionAndTask("Analyze: " + opportunity.get("title"),
            "ANALYZE_OPPORTUNITY", "PROJECT_ANALYST", input,
            key == null || key.isBlank() ? "analyze:" + id + ":" + UUID.randomUUID() : key);
        audit.record(auth.getName(), "OPPORTUNITY_ANALYSIS_QUEUED", "OPPORTUNITY", id, Map.of("taskId", taskId.toString()));
        return Map.of("opportunityId", id, "taskId", taskId, "status", "QUEUED");
    }

    @PostMapping("/{id}/proposal")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> proposal(@PathVariable UUID id, @RequestHeader(value="Idempotency-Key", required=false) String key,
                                       Authentication auth) {
        Map<String,Object> opportunity = get(id);
        if (opportunity.get("analysis_json") == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Analyze the opportunity before drafting a proposal");
        }
        Map<String,Object> input = new LinkedHashMap<>();
        input.put("opportunityId", id.toString());
        input.put("title", opportunity.get("title"));
        input.put("description", opportunity.get("description"));
        input.put("budgetMin", opportunity.get("budget_min"));
        input.put("budgetMax", opportunity.get("budget_max"));
        input.put("currency", opportunity.get("currency"));
        input.put("sourceName", opportunity.get("source_name"));
        input.put("skills", java.util.List.of());
        input.put("operation", "proposal");
        UUID taskId = tasks.createMissionAndTask("Draft proposal: " + opportunity.get("title"),
            "DRAFT_PROPOSAL", "PROPOSAL_WRITER", input,
            key == null || key.isBlank() ? "proposal:" + id + ":" + UUID.randomUUID() : key);
        audit.record(auth.getName(), "PROPOSAL_DRAFT_QUEUED", "OPPORTUNITY", id, Map.of("taskId", taskId.toString()));
        return Map.of("opportunityId", id, "taskId", taskId, "status", "QUEUED");
    }

    @PostMapping("/{id}/approval")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> requestApproval(@PathVariable UUID id, @Valid @RequestBody ApprovalRequest request,
                                               Authentication auth) {
        Map<String,Object> opportunity = get(id);
        if (!"TESTED".equals(opportunity.get("status")) ||
                opportunity.get("analysis_json") == null || opportunity.get("proposal_draft") == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Complete AI analysis, research, verification, test and proposal draft before requesting owner acceptance");
        }
        UUID approvalId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_approvals(id,resource_type,resource_id,action,reason,status)
            VALUES (?,'OPPORTUNITY',?,'OWNER_ACCEPTANCE',?,'PENDING')
            """, approvalId, id, request.reason());
        jdbc.update("UPDATE aic_opportunities SET status='APPROVAL_PENDING', updated_at=now() WHERE id=?", id);
        audit.record(auth.getName(), "APPROVAL_REQUESTED", "OPPORTUNITY", id, Map.of("approvalId", approvalId.toString()));
        notifications.notifyOwner("AIC approval required: " + opportunityTitle(id),
            "An opportunity requires your review.\n\nOpportunity ID: " + id
                + "\nReason: " + request.reason()
                + "\nOpen AIC Dashboard → Approvals to approve or reject. No external action will run automatically.");
        return jdbc.queryForMap("SELECT * FROM aic_approvals WHERE id=?", approvalId);
    }

    private String opportunityTitle(UUID id) {
        return String.valueOf(get(id).get("title"));
    }

    @PostMapping("/{id}/notes")
    public Map<String,Object> updateNotes(@PathVariable UUID id, @RequestBody NotesRequest request, Authentication auth) {
        get(id);
        jdbc.update("UPDATE aic_opportunities SET owner_notes=?, updated_at=now() WHERE id=?", request.notes(), id);
        audit.record(auth.getName(), "OPPORTUNITY_NOTES_UPDATED", "OPPORTUNITY", id, Map.of());
        return get(id);
    }

    @PostMapping("/{id}/convert-to-project")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> convert(@PathVariable UUID id, @Valid @RequestBody ConvertRequest request, Authentication auth) {
        Map<String,Object> opportunity = get(id);
        if (!"APPROVED".equals(opportunity.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Opportunity must be approved by the owner before conversion");
        }
        UUID projectId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_projects(id,opportunity_id,client_name,title,description,contract_amount,currency,status,due_date)
            VALUES (?,?,?,?,?,?,?,'PLANNING',?)
            """, projectId, id, request.clientName(), opportunity.get("title"), opportunity.get("description"),
            opportunity.get("budget_max") == null ? BigDecimal.ZERO : opportunity.get("budget_max"),
            opportunity.get("currency"), request.dueDate());
        jdbc.update("UPDATE aic_opportunities SET status='CONVERTED', updated_at=now() WHERE id=?", id);
        audit.record(auth.getName(), "OPPORTUNITY_CONVERTED", "PROJECT", projectId, Map.of("opportunityId", id.toString()));
        return jdbc.queryForMap("SELECT * FROM aic_projects WHERE id=?", projectId);
    }
}
