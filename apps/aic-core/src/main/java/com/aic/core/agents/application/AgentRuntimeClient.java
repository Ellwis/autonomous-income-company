package com.aic.core.agents.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AgentRuntimeClient {
    private final RestClient client;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final HttpClient discoveryHttpClient;
    private final ThreadLocal<String> llmTaskId = new ThreadLocal<>();
    public <T> T withTaskId(java.util.UUID id, java.util.function.Supplier<T> work) {
        llmTaskId.set(id.toString());
        try {return work.get();} finally {llmTaskId.remove();}
    }
    @Value("${aic.agent-runtime-token:}")
    private String serviceToken;

    public AgentRuntimeClient(
            @Value("${aic.agent-runtime-url:http://agent-runtime:8000}") String baseUrl,
            ObjectMapper objectMapper) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(90));
        this.client = RestClient.builder().baseUrl(this.baseUrl).requestFactory(requestFactory).defaultRequest(spec -> { if (serviceToken != null && !serviceToken.isBlank()) spec.header("X-AIC-Service-Token", serviceToken); if(llmTaskId.get()!=null) spec.header("X-AIC-Task-Id",llmTaskId.get()); }).build();
        this.objectMapper = objectMapper;
        this.discoveryHttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> analyze(Map<String, Object> payload) {
        return client.post().uri("/v1/projects/analyze").body(payload).retrieve().body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> draftProposal(Map<String, Object> payload) {
        return client.post().uri("/v1/proposals/draft").body(payload).retrieve().body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> plan(Map<String, Object> payload) {
        return client.post().uri("/v1/agents/plan").body(payload).retrieve().body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> executeAgent(Map<String, Object> message) {
        return client.post().uri("/v1/agents/execute")

            .body(message).retrieve().body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> researchOpportunity(Map<String, Object> payload) {
        return client.post().uri("/v1/research/opportunity").body(payload).retrieve().body(Map.class);
    }

    public Map<String, Object> discover(Map<String, Object> payload) {
        try {
            List<String> query = new ArrayList<>();
            Object skills = payload.get("profileSkills");
            if (skills instanceof Iterable<?> values) {
                for (Object skill : values) {
                    query.add("profileSkills=" + encode(String.valueOf(skill)));
                }
            }
            query.add("countryCode=" + encode(String.valueOf(payload.getOrDefault("countryCode", ""))));
            query.add("timezone=" + encode(String.valueOf(payload.getOrDefault("timezone", ""))));
            query.add("minFitScore=" + encode(String.valueOf(payload.getOrDefault("minFitScore", 40))));
            query.add("maxCandidates=" + encode(String.valueOf(payload.getOrDefault("maxCandidates", 30))));
            Object sources = payload.get("sourceKeys");
            if (sources instanceof Iterable<?> values) {
                for (Object source : values) query.add("sourceKeys=" + encode(String.valueOf(source)));
            }
            String target = baseUrl + "/v1/scout/discover?" + String.join("&", query);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(target))
                .timeout(Duration.ofSeconds(90))
                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.noBody());
            if (serviceToken != null && !serviceToken.isBlank()) builder.header("X-AIC-Service-Token", serviceToken);
            if (payload.get("llmTaskId") != null) builder.header("X-AIC-Task-Id", String.valueOf(payload.get("llmTaskId")));
            HttpRequest request = builder.build();
            HttpResponse<String> response = discoveryHttpClient.send(
                request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = response.body() == null ? "" : response.body();
                if (detail.length() > 500) detail = detail.substring(0, 500);
                throw new IllegalStateException(
                    "Agent Runtime discovery returned HTTP " + response.statusCode() + ": " + detail);
            }
            return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Unable to serialize or parse opportunity discovery JSON", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to reach Agent Runtime for opportunity discovery", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Opportunity discovery request was interrupted", ex);
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
