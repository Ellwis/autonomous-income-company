package com.aic.core.system.api;

import java.time.Instant;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
public class SystemStatusController {

    @Value("${aic.environment:local}")
    private String environment;

    @Value("${aic.demo-mode:true}")
    private boolean demoMode;

    @Value("${aic.execution-enabled:false}")
    private boolean executionEnabled;

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
            "application", "aic-core",
            "status", "UP",
            "environment", environment,
            "demoMode", demoMode,
            "executionEnabled", executionEnabled,
            "timestamp", Instant.now().toString()
        );
    }
}
