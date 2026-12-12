package com.aic.core.opportunities.application;

import com.aic.core.agents.application.AgentRuntimeClient;
import com.aic.core.notifications.application.NotificationService;
import com.aic.core.system.application.AuditService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OpportunityScoutService {
    private static final Logger log = LoggerFactory.getLogger(OpportunityScoutService.class);
    private static final Map<String, Set<String>> SOURCE_HOSTS = Map.of(
        "REMOTIVE", Set.of("remotive.com", "www.remotive.com"),
        "ARBEITNOW", Set.of("arbeitnow.com", "www.arbeitnow.com"),
        "HIMALAYAS", Set.of("himalayas.app", "www.himalayas.app"),
        "REMOTEOK", Set.of("remoteok.com", "www.remoteok.com")
    );

    private final JdbcTemplate jdbc;
    private final AgentRuntimeClient runtime;
    private final AuditService audit;
    private final NotificationService notifications;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final int intervalMs;
    private final int minFitScore;
    private final int maxCandidates;
    private final String countryCode;
    private final String timezone;
    private final List<String> profileSkills;

    public OpportunityScoutService(
            JdbcTemplate jdbc,
            AgentRuntimeClient runtime,
            AuditService audit,
            NotificationService notifications,
            ObjectMapper mapper,
            @Value("${aic.scout.enabled:true}") boolean enabled,
            @Value("${aic.scout.interval-ms:21600000}") int intervalMs,
            @Value("${aic.scout.min-fit-score:45}") int minFitScore,
            @Value("${aic.scout.max-candidates:40}") int maxCandidates,
            @Value("${aic.scout.country-code:}") String countryCode,
            @Value("${aic.timezone:UTC}") String timezone,
            @Value("${aic.scout.profile-skills:Java,Spring Boot,React,Next.js,TypeScript,Node.js,NestJS,SQL,PostgreSQL,Oracle,Docker,WordPress,WooCommerce,Automation,API Integration,Blockchain,Web3,Solidity}") String skills) {
        this.jdbc = jdbc;
        this.runtime = runtime;
        this.audit = audit;
        this.notifications = notifications;
        this.mapper = mapper;
        this.enabled = enabled;
        this.intervalMs = Math.max(60_000, intervalMs);
        this.minFitScore = Math.max(0, Math.min(100, minFitScore));
        this.maxCandidates = Math.max(1, Math.min(100, maxCandidates));
        String normalizedCountry = countryCode == null ? "" : countryCode.trim().toUpperCase();
        this.countryCode = normalizedCountry.matches("[A-Z]{2}") ? normalizedCountry : "";
        this.timezone = timezone == null ? "" : timezone.trim();
        this.profileSkills = List.of(skills.split(",")).stream()
            .map(String::trim).filter(value -> !value.isBlank()).distinct().limit(40).toList();
    }

    public Map<String, Object> run(String triggeredBy) {
        if (!enabled) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Opportunity discovery is disabled");
        }
        jdbc.update("""
            UPDATE aic_scout_runs
            SET status='FAILED', mode='ERROR', error_summary='Run expired after process interruption', completed_at=now()
            WHERE status='RUNNING' AND started_at < now() - interval '20 minutes'
            """);
        if (!jdbc.queryForList("""
            SELECT id FROM aic_scout_runs
            WHERE started_at > now() - (? * interval '1 millisecond')
            ORDER BY started_at DESC LIMIT 1
            """, intervalMs).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Opportunity discovery is limited to one run every six hours to respect source API limits");
        }
        UUID runId = UUID.randomUUID();
        try {
            jdbc.update("""
                INSERT INTO aic_scout_runs(id, status, triggered_by, mode)
                VALUES (?, 'RUNNING', ?, 'PENDING')
                """, runId, safeActor(triggeredBy));
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An opportunity discovery run is already in progress");
        }

        try {
            List<String> approvedSources = jdbc.queryForList("SELECT source_key FROM aic_opportunity_sources WHERE enabled=TRUE AND terms_review_status='APPROVED' ORDER BY source_key", String.class);
            if (approvedSources.isEmpty()) throw new IllegalStateException("No opportunity source is enabled with approved terms");
            Map<String, Object> response = runtime.discover(Map.of(
                "llmTaskId", runId.toString(),
                "profileSkills", profileSkills,
                "countryCode", countryCode,
                "timezone", timezone,
                "minFitScore", minFitScore,
                "maxCandidates", maxCandidates,
                "sourceKeys", approvedSources
            ));
            List<Map<String, Object>> candidates = candidateList(response.get("candidates"));
            int inserted = 0;
            int duplicateInDatabase = 0;
            for (Map<String, Object> candidate : candidates) {
                if (!isTrustedCandidate(candidate)) continue;
                int saved = saveCandidate(candidate);
                if (saved == 1) inserted++;
                else duplicateInDatabase++;
            }

            Map<String, Object> sourceStats = objectMap(response.get("sources"));
            for (var sourceEntry : sourceStats.entrySet()) {
                Map<String,Object> stats = objectMap(sourceEntry.getValue());
                String sourceStatus = String.valueOf(stats.getOrDefault("status", "UNKNOWN")).toUpperCase();
                jdbc.update("UPDATE aic_opportunity_sources SET last_scan_at=now(),last_scan_status=?,updated_at=now() WHERE source_key=?",
                    sourceStatus, sourceEntry.getKey().toUpperCase());
            }
            String mode = switch (String.valueOf(response.get("mode")).toLowerCase()) {
                case "live" -> "LIVE";
                case "mixed" -> "MIXED";
                case "error" -> "ERROR";
                default -> "DEMO";
            };
            String status = normalizeRunStatus(response.get("status"), sourceStats);
            List<String> errors = stringList(response.get("sourceErrors"));
            String errorSummary = errors.isEmpty() ? null : String.join("\n", errors);
            int seen = intValue(response.get("candidatesSeen"), candidates.size());
            int duplicateCount = intValue(response.get("duplicatesRemoved"), 0) + duplicateInDatabase;
            int rejected = intValue(response.get("rejected"), 0);
            Map<String, Object> runDetails = new LinkedHashMap<>(sourceStats);
            if (response.get("llm") instanceof Map<?, ?>) runDetails.put("LLM", objectMap(response.get("llm")));
            runDetails.put("SCOUT", Map.of(
                "candidatesTruncated", intValue(response.get("candidatesTruncated"), 0),
                "ownerCountryCode", response.get("ownerCountryCode") == null ? "" : response.get("ownerCountryCode"),
                "ownerTimezone", response.get("ownerTimezone") == null ? "" : response.get("ownerTimezone")
            ));

            jdbc.update("""
                UPDATE aic_scout_runs
                SET status=?, mode=?, sources_json=?::jsonb, error_summary=?,
                    candidates_seen=?, candidates_new=?, candidates_duplicate=?,
                    candidates_rejected=?, completed_at=now()
                WHERE id=?
                """, status, mode, json(runDetails), errorSummary, seen, inserted,
                duplicateCount, rejected, runId);

            audit.record(safeActor(triggeredBy), "SCOUT_RUN_" + status, "SCOUT_RUN", runId,
                Map.of("mode", mode, "candidatesSeen", seen, "newCandidates", inserted,
                    "duplicates", duplicateCount, "rejected", rejected,
                    "candidatesTruncated", intValue(response.get("candidatesTruncated"), 0)));

            // Job feed discovery is report-only. No outreach or new-lead alerts.
            log.info("Scout run {} finished: status={}, mode={}, new={}, duplicates={}, rejected={}",
                runId, status, mode, inserted, duplicateCount, rejected);
        } catch (Exception ex) {
            String message = safeMessage(ex);
            jdbc.update("""
                UPDATE aic_scout_runs SET status='FAILED', mode='ERROR',
                    error_summary=?, completed_at=now() WHERE id=?
                """, message, runId);
            log.error("Opportunity scout run {} failed: {}", runId, message);
        }
        return getRun(runId);
    }

    public Map<String, Object> status() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("enabled", enabled);
        response.put("intervalMs", intervalMs);
        response.put("nextRunIntervalHours", intervalMs / 3_600_000.0);
        response.put("profileSkills", profileSkills);
        response.put("countryCode", countryCode);
        response.put("timezone", timezone);
        response.put("sources", jdbc.queryForList("SELECT source_key,display_name,enabled,terms_review_status,last_scan_at,last_scan_status FROM aic_opportunity_sources ORDER BY source_key"));
        response.put("latestRun", jdbc.queryForList(
            "SELECT * FROM aic_scout_runs ORDER BY started_at DESC LIMIT 1"
        ).stream().findFirst().orElse(null));
        response.put("totalDiscovered", jdbc.queryForObject(
            "SELECT count(*) FROM aic_opportunities WHERE source_key IS NOT NULL", Integer.class));
        response.put("executionEnabled", false);
        return response;
    }

    public List<Map<String, Object>> recentRuns(int limit) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        return jdbc.queryForList(
            "SELECT * FROM aic_scout_runs ORDER BY started_at DESC LIMIT ?", safeLimit);
    }

    private int saveCandidate(Map<String, Object> candidate) throws JsonProcessingException {
        String sourceName = String.valueOf(candidate.get("sourceName")).toUpperCase();
        String sourceKey = String.valueOf(candidate.get("sourceKey"));
        String title = String.valueOf(candidate.get("title")).trim();
        String description = String.valueOf(candidate.get("description")).trim();
        String sourceUrl = String.valueOf(candidate.get("sourceUrl"));
        String category = String.valueOf(candidate.getOrDefault("category", "SOFTWARE_DEVELOPMENT"));
        Map<String, Object> analysis = objectMap(candidate.get("analysis"));
        Map<String, Object> sourceMetadata = objectMap(candidate.get("metadata"));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("company", candidate.get("company"));
        metadata.put("metadata", sourceMetadata);
        metadata.put("matchedSkills", candidate.get("matchedSkills"));
        metadata.put("discoveryProvider", analysis.getOrDefault("provider", "unknown"));
        Integer fitScore = nullableInt(analysis.get("fitScore"));
        Integer riskScore = nullableInt(analysis.get("riskScore"));
        Object estimatedHours = analysis.get("estimatedHours");
        String publishedAt = candidate.get("publishedAt") == null ? null : String.valueOf(candidate.get("publishedAt"));
        String company = candidate.get("company") == null ? null : String.valueOf(candidate.get("company"));
        String location = sourceMetadata.get("location") == null ? null : String.valueOf(sourceMetadata.get("location"));
        String employmentType = sourceMetadata.get("employmentType") == null ? null : String.valueOf(sourceMetadata.get("employmentType"));
        String salary = sourceMetadata.get("salary") == null ? null : String.valueOf(sourceMetadata.get("salary"));
        Object remote = sourceMetadata.get("remote");

        return jdbc.update("""
            INSERT INTO aic_opportunities(
                title, description, source_name, source_url, category, currency, status,
                source_key, source_published_at, discovery_summary, discovery_metadata,
                source_company, source_location, source_employment_type, source_salary, source_is_remote,
                source_country_eligibility, fit_score, risk_score, estimated_hours, analysis_json
            )
            VALUES (?, ?, ?, ?, ?, 'USD', 'ANALYZED', ?, CAST(? AS timestamptz), ?, ?::jsonb,
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            ON CONFLICT DO NOTHING
            """,
            title, description, sourceName, sourceUrl, category, sourceKey, publishedAt,
            String.valueOf(analysis.getOrDefault("summary", "AI screening completed; owner review required.")),
            json(metadata), company, location, employmentType, salary, remote,
            ("INELIGIBLE".equals(normalizeEligibility(analysis.get("countryEligibility"))) ? "INELIGIBLE" : normalizeEligibility(sourceMetadata.get("countryEligibility"))),
            fitScore, riskScore, estimatedHours, json(analysis));
    }

    private boolean isTrustedCandidate(Map<String, Object> candidate) {
        try {
            String sourceName = String.valueOf(candidate.get("sourceName")).toUpperCase();
            String sourceKey = String.valueOf(candidate.get("sourceKey"));
            String title = String.valueOf(candidate.get("title")).trim();
            String description = String.valueOf(candidate.get("description")).trim();
            URI uri = URI.create(String.valueOf(candidate.get("sourceUrl")));
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
            return SOURCE_HOSTS.containsKey(sourceName)
                && SOURCE_HOSTS.get(sourceName).contains(host)
                && "https".equalsIgnoreCase(uri.getScheme())
                && uri.getUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && uri.getPath() != null && !uri.getPath().isBlank()
                && sourceKey.startsWith(sourceName + ":")
                && sourceKey.length() <= 255
                && !title.isBlank() && title.length() <= 300
                && description.length() >= 20 && description.length() <= 20_000
                && candidate.get("analysis") instanceof Map<?, ?>;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private void notifyNewOpportunities(UUID runId, int inserted) {
        String body = "AIC discovered " + inserted + " new opportunity lead(s).\n"
            + "Scout run: " + runId + "\n\n"
            + "Open the private AIC dashboard to review listings and their original source links. "
            + "Country eligibility, official terms, payout evidence and legitimacy still require owner verification.\n";
        notifications.notifyOwner("AIC found " + inserted + " new opportunity lead(s)", body);
    }

    private Map<String, Object> getRun(UUID id) {
        return jdbc.queryForMap("SELECT * FROM aic_scout_runs WHERE id=?", id);
    }

    private List<Map<String, Object>> candidateList(Object value) {
        if (!(value instanceof List<?> values)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : values) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> normalized = new LinkedHashMap<>();
                map.forEach((key, val) -> normalized.put(String.valueOf(key), val));
                result.add(normalized);
            }
        }
        return result;
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) return new LinkedHashMap<>();
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, val) -> result.put(String.valueOf(key), val));
        return result;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().map(String::valueOf).toList();
    }

    private String normalizeRunStatus(Object value, Map<String, Object> sourceStats) {
        String status = String.valueOf(value == null ? "" : value).toUpperCase();
        if (Set.of("COMPLETED", "PARTIAL", "FAILED").contains(status)) return status;
        boolean anySuccess = sourceStats.values().stream().anyMatch(item ->
            item instanceof Map<?, ?> map && "OK".equalsIgnoreCase(String.valueOf(map.get("status"))));
        boolean anyFailure = sourceStats.values().stream().anyMatch(item ->
            item instanceof Map<?, ?> map && "ERROR".equalsIgnoreCase(String.valueOf(map.get("status"))));
        return anySuccess ? (anyFailure ? "PARTIAL" : "COMPLETED") : "FAILED";
    }

    private int intValue(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private Integer nullableInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private String normalizeEligibility(Object value) {
        String eligibility = value == null ? "UNKNOWN" : String.valueOf(value).toUpperCase();
        return Set.of("ELIGIBLE", "INELIGIBLE", "UNKNOWN").contains(eligibility) ? eligibility : "UNKNOWN";
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Unable to serialize scout result", ex);
        }
    }

    private String safeActor(String value) {
        return value == null || value.isBlank() ? "SYSTEM" : value.substring(0, Math.min(255, value.length()));
    }

    private String safeMessage(Exception ex) {
        String value = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        return value.length() > 900 ? value.substring(0, 900) : value;
    }
}
