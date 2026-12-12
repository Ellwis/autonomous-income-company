package com.aic.core.autonomy;

import com.aic.core.system.application.AuditService;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/autonomy")
public class AutonomyController {
    private final AutonomyReport report; private final JdbcTemplate db; private final AuditService audit;
    public AutonomyController(AutonomyReport report,JdbcTemplate db,AuditService audit){this.report=report;this.db=db;this.audit=audit;}
    record Kill(Boolean enabled){}
    @GetMapping public Map<String,Object> report(){return report.report();}
    @PostMapping("/kill-switch") @Transactional
    public Map<String,Object> kill(@RequestBody Kill request, Authentication auth){
        if(auth==null || !auth.isAuthenticated() || auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_OWNER")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Authenticated owner required");
        if(request.enabled()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.query("SELECT pg_advisory_xact_lock(7461832901)", rs -> {});
        db.update("UPDATE aic_autonomy_controls SET kill_switch=?,updated_at=now() WHERE id=1",request.enabled());
        audit.record(auth.getName(),"AUTONOMY_KILL_SWITCH","SYSTEM",UUID.randomUUID(),Map.of("enabled",request.enabled()));
        return report.report();
    }
}
