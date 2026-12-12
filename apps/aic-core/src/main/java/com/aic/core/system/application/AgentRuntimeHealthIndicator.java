package com.aic.core.system.application;

import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component("agentRuntime")
public class AgentRuntimeHealthIndicator implements HealthIndicator {
    private final RestClient client;

    public AgentRuntimeHealthIndicator(
            @Value("${aic.agent-runtime-url:http://agent-runtime:8000}") String baseUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(2));
        this.client = RestClient.builder()
            .baseUrl(baseUrl.replaceAll("/+$", ""))
            .requestFactory(requestFactory)
            .build();
    }

    @Override
    public Health health() {
        try {
            Map<?, ?> response = client.get().uri("/health").retrieve().body(Map.class);
            if (response == null || !"UP".equalsIgnoreCase(String.valueOf(response.get("status")))) {
                return Health.down().withDetail("dependency", "agent-runtime")
                    .withDetail("reason", "Runtime health response was not UP").build();
            }
            return Health.up().withDetail("dependency", "agent-runtime").build();
        } catch (Exception ex) {
            return Health.down().withDetail("dependency", "agent-runtime")
                .withDetail("reason", ex.getClass().getSimpleName()).build();
        }
    }
}
