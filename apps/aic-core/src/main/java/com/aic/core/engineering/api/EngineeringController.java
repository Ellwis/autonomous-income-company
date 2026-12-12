package com.aic.core.engineering.api;

import com.aic.core.system.application.AuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/engineering")
public class EngineeringController {
    public record CreateIssueRequest(@NotBlank @Size(max=300) String title,
        @NotBlank @Size(min=10,max=12000) String description,
        @Size(max=16) String severity, @Size(max=80) String category,
        @Size(max=300) String repository, @Size(max=1000) String filePath) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public EngineeringController(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc; this.audit = audit;
    }

    @GetMapping("/issues")
    public Map<String,Object> issues(@RequestParam(defaultValue="ALL") String status) {
        return Map.of("data", jdbc.queryForList("""
            SELECT * FROM aic_engineering_issues
            WHERE (?='ALL' OR status=?) ORDER BY
              CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END,
              created_at DESC LIMIT 200
            """, status.toUpperCase(), status.toUpperCase()));
    }

    @PostMapping("/issues")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createIssue(@Valid @RequestBody CreateIssueRequest request, Authentication auth) {
        String severity = request.severity() == null ? "MEDIUM" : request.severity().toUpperCase();
        if (!java.util.Set.of("LOW","MEDIUM","HIGH","CRITICAL").contains(severity))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid issue severity");
        UUID id = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_engineering_issues(id,title,description,severity,category,repository,file_path,status,created_by)
            VALUES (?,?,?,?,?,?,?,'OPEN',?)
            """, id, request.title().trim(), request.description().trim(), severity,
            request.category() == null ? "BUG" : request.category(), request.repository(),
            request.filePath(), auth.getName());
        audit.record(auth.getName(), "ENGINEERING_ISSUE_CREATED", "ENGINEERING_ISSUE", id, Map.of("severity", severity));
        return jdbc.queryForMap("SELECT * FROM aic_engineering_issues WHERE id=?", id);
    }

    @GetMapping("/issues/{id}")
    public Map<String,Object> issue(@PathVariable UUID id) {
        var rows = jdbc.queryForList("SELECT * FROM aic_engineering_issues WHERE id=?", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Engineering issue not found");
        var result = rows.getFirst();
        result.put("plans", jdbc.queryForList("SELECT * FROM aic_code_change_plans WHERE issue_id=? ORDER BY created_at DESC", id));
        return result;
    }

    @PostMapping("/issues/{id}/plan")
    public Map<String,Object> plan(@PathVariable UUID id, Authentication auth) {
        Map<String,Object> issue = issue(id);
        String plan = """
            1. Reproduce the issue with a focused test.
            2. Identify the smallest affected module and its public contract.
            3. Implement a minimal change in a dedicated feature branch.
            4. Add unit and integration coverage for the failure and regression path.
            5. Run formatting, tests, dependency checks and static analysis.
            6. Open a pull request for owner review. Do not merge or deploy automatically.
            """;
        String tests = "Unit test for the reported behavior; integration test for affected persistence/API boundary; regression suite; security scan.";
        String risk = "No code was changed. A human reviewer must validate scope, test evidence, security impact and branch protection before merge.";
        UUID planId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_code_change_plans(id,issue_id,proposed_change,test_plan,risk_assessment,status)
            VALUES (?,?,?,?,?,'DRAFT')
            """, planId, id, plan, tests, risk);
        audit.record(auth.getName(), "ENGINEERING_PLAN_DRAFTED", "ENGINEERING_ISSUE", id, Map.of("planId", planId.toString()));
        return jdbc.queryForMap("SELECT * FROM aic_code_change_plans WHERE id=?", planId);
    }

    @GetMapping("/runs")
    public Map<String,Object> runs() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_code_change_plans ORDER BY created_at DESC LIMIT 200"));
    }

    @GetMapping("/git/operations")
    public Map<String,Object> gitOperations() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_git_operations ORDER BY created_at DESC LIMIT 200"),
            "integrationEnabled", false,
            "notice", "GitHub API actions remain disabled until a real GitHub App and an actual repository are configured.");
    }
}
