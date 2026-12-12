package com.aic.core.agents.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class AgentRuntimeClientTest {
    @Test
    void discoveryRequestSendsEncodedQueryParametersWithoutRequiringAJsonBody() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> query = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/scout/discover", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            query.set(exchange.getRequestURI().getRawQuery());
            byte[] response = "{\"mode\":\"demo\",\"candidates\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AgentRuntimeClient client = new AgentRuntimeClient(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                new ObjectMapper()
            );

            Map<String, Object> response = client.discover(Map.of(
                "profileSkills", List.of("Java", "Spring Boot"),
                "countryCode", "IR",
                "minFitScore", 45,
                "maxCandidates", 40,
                "sourceKeys", List.of("REMOTIVE")
            ));

            assertThat(requestBody.get()).isEmpty();
            assertThat(query.get()).contains("profileSkills=Java", "profileSkills=Spring+Boot", "countryCode=IR", "sourceKeys=REMOTIVE");
            assertThat(response).containsEntry("mode", "demo");
            assertThat(response.get("candidates")).isEqualTo(List.of());
        } finally {
            server.stop(0);
        }
    }
}
