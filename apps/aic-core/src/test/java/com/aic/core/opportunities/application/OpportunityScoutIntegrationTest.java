package com.aic.core.opportunities.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.when;

import com.aic.core.agents.application.AgentRuntimeClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.scout.scheduler-enabled=false",
    "aic.owner-notification-email="
})
@AutoConfigureMockMvc
@Transactional
class OpportunityScoutIntegrationTest {
    @Autowired private OpportunityScoutService scout;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private AgentRuntimeClient runtime;

    @BeforeEach
    void isolateScoutCooldownHistory() {
        jdbc.update("DELETE FROM aic_scout_runs");
    }

    @Test
    void persistsNewRemoteListingWithOriginalAttributionAndAnalysis() {
        Map<String, Object> metadata = Map.of(
            "location", "Worldwide",
            "employmentType", "Contract",
            "salary", "$40,000 - $60,000",
            "tags", List.of("Software Development"),
            "remote", true
        );
        Map<String, Object> analysis = new LinkedHashMap<>();
        analysis.put("fitScore", 88);
        analysis.put("riskScore", 18);
        analysis.put("estimatedHours", null);
        analysis.put("summary", "Good match for Java and Spring Boot.");
        analysis.put("provider", "deterministic-demo");
        analysis.put("recommended", true);

        jdbc.update("UPDATE aic_opportunity_sources SET enabled=TRUE WHERE source_key='REMOTIVE'");
        Map<String, Object> candidate = new LinkedHashMap<>();
        candidate.put("sourceKey", "REMOTIVE:integration-test-1");
        candidate.put("sourceName", "REMOTIVE");
        candidate.put("sourceUrl", "https://remotive.com/remote-jobs/software-dev/java-spring-integration-test-1");
        candidate.put("title", "Java Spring Boot Contract Developer");
        candidate.put("description", "Build Spring Boot REST APIs with Java, PostgreSQL and automated tests.");
        candidate.put("company", "Example Engineering");
        candidate.put("category", "API_INTEGRATION");
        candidate.put("publishedAt", "2026-12-10T10:00:00Z");
        candidate.put("matchedSkills", List.of("Java", "Spring Boot"));
        candidate.put("metadata", metadata);
        candidate.put("analysis", analysis);

        when(runtime.discover(anyMap())).thenReturn(Map.of(
            "mode", "demo",
            "status", "COMPLETED",
            "candidatesSeen", 1,
            "duplicatesRemoved", 0,
            "rejected", 0,
            "sources", Map.of("REMOTIVE", Map.of("status", "OK", "matched", 1)),
            "candidates", List.of(candidate)
        ));

        Map<String, Object> run = scout.run("owner@aic.test");

        assertThat(run.get("status")).isEqualTo("COMPLETED");
        assertThat(run.get("candidates_new")).isEqualTo(1);

        Map<String, Object> stored = jdbc.queryForMap("""
            SELECT title, source_name, source_url, source_company, source_location,
                   source_employment_type, source_salary, source_is_remote,
                   fit_score, risk_score, source_country_eligibility, status, source_key
            FROM aic_opportunities WHERE source_key=?
            """, "REMOTIVE:integration-test-1");
        assertThat(stored.get("title")).isEqualTo("Java Spring Boot Contract Developer");
        assertThat(stored.get("source_name")).isEqualTo("REMOTIVE");
        assertThat(stored.get("source_url")).isEqualTo("https://remotive.com/remote-jobs/software-dev/java-spring-integration-test-1");
        assertThat(stored.get("source_company")).isEqualTo("Example Engineering");
        assertThat(stored.get("source_location")).isEqualTo("Worldwide");
        assertThat(stored.get("source_employment_type")).isEqualTo("Contract");
        assertThat(stored.get("source_salary")).isEqualTo("$40,000 - $60,000");
        assertThat(stored.get("source_is_remote")).isEqualTo(true);
        assertThat(stored.get("fit_score")).isEqualTo(88);
        assertThat(stored.get("risk_score")).isEqualTo(18);
        assertThat(stored.get("source_country_eligibility")).isEqualTo("UNKNOWN");
        assertThat(stored.get("status")).isEqualTo("ANALYZED");
    }
}
