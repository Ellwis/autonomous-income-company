package com.aic.core.agents.application;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AgentRuntimeClient {
    private final RestClient client;
    public AgentRuntimeClient(@Value("${aic.agent-runtime-url:http://agent-runtime:8000}") String baseUrl) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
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
}
