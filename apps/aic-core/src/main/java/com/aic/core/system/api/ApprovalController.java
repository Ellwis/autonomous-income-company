package com.aic.core.system.api;

import com.aic.core.system.application.AuditService;
import com.aic.core.notifications.application.NotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {
    public record DecisionRequest(boolean approved, @Size(max=2000) String note) {}
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public ApprovalController(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc; this.audit = audit; this.notifications = notifications;
    }

    @GetMapping
    public Map<String,Object> list(@RequestParam(defaultValue="PENDING") String status) {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_approvals WHERE status=? ORDER BY requested_at DESC LIMIT 200", status.toUpperCase()));
    }

    @PostMapping("/{id}/decision")
    @Transactional
    public Map<String,Object> decide(@PathVariable UUID id, @Valid @RequestBody DecisionRequest request, Authentication auth) {
        Map<String,Object> approval;
        try { approval = jdbc.queryForMap("SELECT * FROM aic_approvals WHERE id=? FOR UPDATE", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException ex) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Approval not found"); }
        if (!"PENDING".equals(approval.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval has already been decided");
        String status = request.approved() ? "APPROVED" : "REJECTED";
        int updated = jdbc.update("""
            UPDATE aic_approvals SET status=?, decision_note=?, decided_at=now(),
              decided_by=(SELECT id FROM aic_users WHERE email=?) WHERE id=? AND status='PENDING'
            """, status, request.note(), auth.getName(), id);
        if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval was decided by another request");
        String resourceType = String.valueOf(approval.get("resource_type"));
        UUID resourceId = (UUID) approval.get("resource_id");
        if ("OPPORTUNITY".equals(resourceType)) {
            jdbc.update("UPDATE aic_opportunities SET status=?, updated_at=now() WHERE id=?",
                request.approved() ? "APPROVED" : "REJECTED", resourceId);
        }
        audit.record(auth.getName(), request.approved() ? "APPROVAL_ACCEPTED" : "APPROVAL_REJECTED",
            resourceType, resourceId, Map.of("approvalId", id.toString(), "note", request.note() == null ? "" : request.note()));
        notifications.notifyOwner("AIC approval " + status.toLowerCase(),
            "Your decision was recorded.\n\nResource: " + resourceType + "\nResource ID: " + resourceId
                + "\nDecision: " + status + "\nNote: " + (request.note() == null ? "" : request.note()));
        return jdbc.queryForMap("SELECT * FROM aic_approvals WHERE id=?", id);
    }
}
