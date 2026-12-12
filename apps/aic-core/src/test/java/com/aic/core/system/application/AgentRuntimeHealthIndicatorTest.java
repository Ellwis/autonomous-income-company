package com.aic.core.system.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AgentRuntimeHealthIndicatorTest {
    @Test
    void reportsUpWhenRuntimeHealthEndpointReturnsUp() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            byte[] body = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var indicator = new AgentRuntimeHealthIndicator(
                "http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsDownWhenRuntimeIsUnreachable() {
        var indicator = new AgentRuntimeHealthIndicator("http://127.0.0.1:1");

        assertThat(indicator.health().getStatus().getCode()).isEqualTo("DOWN");
    }
}
