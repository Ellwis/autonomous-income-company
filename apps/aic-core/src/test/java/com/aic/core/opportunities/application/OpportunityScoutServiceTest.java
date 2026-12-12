package com.aic.core.opportunities.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aic.core.agents.application.AgentRuntimeClient;
import com.aic.core.notifications.application.NotificationService;
import com.aic.core.system.application.AuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class OpportunityScoutServiceTest {
    private JdbcTemplate jdbc;
    private AgentRuntimeClient runtime;
    private AuditService audit;
    private NotificationService notifications;
    private OpportunityScoutService scout;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        runtime = mock(AgentRuntimeClient.class);
        audit = mock(AuditService.class);
        notifications = mock(NotificationService.class);
        scout = new OpportunityScoutService(
            jdbc, runtime, audit, notifications, new ObjectMapper(),
            true, 21_600_000, 45, 40, "IR", "UTC", "Java,Spring Boot,React"
        );
        when(jdbc.update(contains("INSERT INTO aic_scout_runs"), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForList(contains("SELECT source_key FROM aic_opportunity_sources"), eq(String.class)))
            .thenReturn(List.of("REMOTIVE"));
        when(jdbc.queryForMap(contains("SELECT * FROM aic_scout_runs WHERE id=?"), any(Object[].class)))
            .thenReturn(Map.of("status", "COMPLETED", "candidates_new", 1));
    }

    @Test
    void persistsOnlyCandidatesFromAnApprovedSourceHost() {
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("fitScore", 88);
        analysis.put("riskScore", 18);
        analysis.put("estimatedHours", null);
        analysis.put("summary", "Good match for Java and Spring Boot.");
        analysis.put("provider", "llm");

        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("sourceKey", "REMOTIVE:101");
        candidate.put("sourceName", "REMOTIVE");
        candidate.put("sourceUrl", "https://remotive.com/remote-jobs/java-spring-developer-101");
        candidate.put("title", "Java Spring Boot Developer");
        candidate.put("description", "Build Spring Boot REST APIs with Java and PostgreSQL.");
        candidate.put("category", "API_INTEGRATION");
        candidate.put("publishedAt", "2026-12-10T10:00:00Z");
        candidate.put("company", "Example Labs");
        candidate.put("metadata", Map.of("location", "Worldwide", "remote", true));
        candidate.put("matchedSkills", List.of("Java", "Spring Boot"));
        candidate.put("analysis", analysis);

        when(runtime.discover(anyMap())).thenReturn(Map.of(
            "mode", "live",
            "status", "COMPLETED",
            "candidatesSeen", 1,
            "duplicatesRemoved", 0,
            "rejected", 0,
            "sources", Map.of("REMOTIVE", Map.of("status", "OK", "matched", 1)),
            "candidates", List.of(candidate)
        ));
        when(jdbc.update(contains("INSERT INTO aic_opportunities"), any(Object[].class))).thenReturn(1);

        Map<String, Object> result = scout.run("owner@local.test");

        assertThat(result.get("status")).isEqualTo("COMPLETED");
        verify(jdbc).update(contains("INSERT INTO aic_opportunities"), any(Object[].class));
        verify(runtime).discover(argThat(payload -> List.of("REMOTIVE").equals(payload.get("sourceKeys"))
            && "IR".equals(payload.get("countryCode")) && "UTC".equals(payload.get("timezone"))));
        verify(audit).record(any(), contains("SCOUT_RUN_COMPLETED"), contains("SCOUT_RUN"), any(), anyMap());
        verify(notifications, org.mockito.Mockito.never()).notifyOwner(any(), any());
    }

    @Test
    void blocksScansThatWouldExceedTheSixHourSourceCooldown() {
        when(jdbc.queryForList(contains("SELECT id FROM aic_scout_runs"), any(Object[].class)))
            .thenReturn(List.of(Map.of("id", "previous-run")));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> scout.run("owner@local.test"))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
            .hasMessageContaining("one run every six hours");

        org.mockito.Mockito.verify(runtime, org.mockito.Mockito.never()).discover(anyMap());
    }

    @Test
    void rejectsCandidateLinksOutsideTheApprovedSourceHostAllowList() {
        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("sourceKey", "REMOTIVE:101");
        candidate.put("sourceName", "REMOTIVE");
        candidate.put("sourceUrl", "https://example.net/fake-job");
        candidate.put("title", "Java Spring Boot Developer");
        candidate.put("description", "Build Spring Boot REST APIs with Java and PostgreSQL.");
        candidate.put("analysis", Map.of("fitScore", 80, "riskScore", 20));
        when(runtime.discover(anyMap())).thenReturn(Map.of(
            "mode", "demo",
            "status", "COMPLETED",
            "candidatesSeen", 1,
            "sources", Map.of("REMOTIVE", Map.of("status", "OK")),
            "candidates", List.of(candidate)
        ));

        scout.run("owner@local.test");

        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.never())
            .update(contains("INSERT INTO aic_opportunities"), any(Object[].class));
        verify(notifications, org.mockito.Mockito.never()).notifyOwner(any(), any());
    }
}
