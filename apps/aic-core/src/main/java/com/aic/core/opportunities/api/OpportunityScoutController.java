package com.aic.core.opportunities.api;

import com.aic.core.opportunities.application.OpportunityScoutService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/scout")
public class OpportunityScoutController {
    private final OpportunityScoutService scout;

    public OpportunityScoutController(OpportunityScoutService scout) {
        this.scout = scout;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return scout.status();
    }

    @GetMapping("/runs")
    public Map<String, Object> runs(@RequestParam(defaultValue = "10") int limit) {
        return Map.of("data", scout.recentRuns(limit));
    }

    @PostMapping("/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> run(Authentication authentication) {
        return scout.run(authentication == null ? "OWNER" : authentication.getName());
    }
}
