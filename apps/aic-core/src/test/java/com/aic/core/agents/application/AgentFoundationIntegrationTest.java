package com.aic.core.agents.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aic.core.security.JwtService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.security.enabled=true",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.session-cookie-secure=false",
    "aic.mfa-required=true",
    "aic.encryption-key=this-is-a-test-encryption-key-with-more-than-32-characters",
    "aic.task.lease-seconds=30",
    "aic.task-poll-interval-ms=3600000",
    "aic.task-recovery-interval-ms=3600000"
})
@Transactional
@AutoConfigureMockMvc
class AgentFoundationIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private ObjectMapper mapper;
    @Autowired private AgentRegistryService registry;
    @Autowired private AgentOrchestrator orchestrator;
    @Autowired private AgentTaskLeaseService leases;
    @Autowired private AgentTaskResultService results;
    @Autowired private AgentMemoryService memory;
    @Autowired private AgentToolRegistryService tools;
    @Autowired private AgentToolInvocationService invocation;

    @AfterEach
    void cleanUpCommittedToolMemory() {
        TransactionTemplate cleanup = new TransactionTemplate(transactionManager);
        cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        cleanup.executeWithoutResult(status ->
            jdbc.update("DELETE FROM aic_agent_memories WHERE summary IN ('API registry memory', 'Indigo invocation memory')"));
    }

    @Test
    void registryContainsElevenRequiredSpecialistsWithIndependentWorkflowKeys() {
        Set<String> required = Set.of(
            "CEO_AGENT", "OPPORTUNITY_SCOUT_AGENT", "RESEARCH_AGENT", "VERIFICATION_AGENT",
            "STRATEGY_AGENT", "EXECUTION_AGENT", "SOFTWARE_ENGINEER_AGENT",
            "MARKETING_AGENT", "FINANCE_AGENT", "LEARNING_AGENT", "SECURITY_AGENT"
        );
        var definitions = registry.list().stream()
            .filter(agent -> required.contains(agent.agentKey())).toList();

        assertThat(definitions).hasSize(11);
        assertThat(definitions.stream().filter(agent -> !"EXECUTION_AGENT".equals(agent.agentKey())))
            .allMatch(AgentRegistryService.AgentDefinition::workflowAvailable);
        assertThat(definitions.stream().map(AgentRegistryService.AgentDefinition::workflowKey).collect(Collectors.toSet()))
            .hasSize(11);
        var execution = registry.get("EXECUTION_AGENT");
        assertThat(execution.enabled()).isFalse();
        assertThat(execution.status()).isEqualTo("DISABLED");
        assertThat(execution.workflowAvailable()).isFalse();
        assertThat(execution.toolAllowlist()).isEmpty();
    }

    @Test
    void orchestratorPersistsVersionedStructuredMessagesAndIsIdempotent() {
        String key = "agent-foundation:" + UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        Map<String, Object> input = Map.of("goal", "Validate a permitted online service opportunity");

        var first = orchestrator.submit("CEO_AGENT", input, key, correlation, 70, "owner@aic.test");
        var duplicate = orchestrator.submit("CEO_AGENT", input, key, correlation, 70, "owner@aic.test");

        assertThat(first.duplicate()).isFalse();
        assertThat(duplicate.duplicate()).isTrue();
        assertThat(duplicate.messageId()).isEqualTo(first.messageId());
        assertThat(duplicate.taskId()).isEqualTo(first.taskId());
        assertThat(jdbc.queryForObject("SELECT schema_version FROM aic_agent_messages WHERE id=?",
            String.class, first.messageId())).isEqualTo("1.0");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_messages WHERE id=?",
            String.class, first.messageId())).isEqualTo("QUEUED");
        assertThat(jdbc.queryForObject("SELECT task_type FROM aic_agent_tasks WHERE id=?",
            String.class, first.taskId())).isEqualTo("EXECUTE_AGENT");
        assertThat(jdbc.queryForObject("SELECT priority FROM aic_agent_tasks WHERE id=?",
            Integer.class, first.taskId())).isEqualTo(70);
    }

    @Test
    void structuredMessageMovesThroughProcessingToSucceededWithTaskResult() throws Exception {
        var submission = orchestrator.submit("CEO_AGENT",
            Map.of("goal", "Validate a safe and legal software service"),
            "agent-success:" + UUID.randomUUID(), null, 30, "owner@aic.test");

        assertThat(leases.claimNext("agent-runtime-worker")).isPresent();
        boolean completed = results.complete(submission.taskId(), "agent-runtime-worker", "EXECUTE_AGENT",
            Map.of("messageId", submission.messageId().toString()),
            Map.of("status", "SUCCEEDED", "workflowKey", "CEO_PLANNING",
                "result", Map.of("nextActions", java.util.List.of())));

        assertThat(completed).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_messages WHERE id=?",
            String.class, submission.messageId())).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT status FROM aic_agent_tasks WHERE id=?",
            String.class, submission.taskId())).isEqualTo("SUCCEEDED");
    }

    @Test
    void orchestratorRejectsDisabledAgentAndInvalidInputSchema() {
        assertThatThrownBy(() -> orchestrator.submit("EXECUTION_AGENT",
            Map.of("approvedAction", Map.of()), null, null, 0, "owner"))
            .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> orchestrator.submit("WEB_SCOUT",
            Map.of("profileSkills", java.util.List.of("Java")), null, null, 0, "owner"))
            .isInstanceOf(ResponseStatusException.class);

        assertThatThrownBy(() -> orchestrator.submit("CEO_AGENT",
            Map.of(), null, null, 0, "owner"))
            .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void ownerApiSubmitsStructuredMessagesAndExposesMessageStatus() throws Exception {
        Cookie session = new Cookie("AIC_SESSION", jwt.issue("owner@aic.test", 3600));
        String key = "agent-api:" + UUID.randomUUID();
        var response = mockMvc.perform(post("/api/v1/agent-registry/CEO_AGENT/messages")
                .cookie(session)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"input":{"goal":"Validate a legal and permitted online service"},"priority":55}
                    """))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("QUEUED"))
            .andReturn();

        JsonNode body = mapper.readTree(response.getResponse().getContentAsString());
        String messageId = body.get("messageId").asText();
        mockMvc.perform(get("/api/v1/agent-messages/" + messageId).cookie(session))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.schema_version").value("1.0"))
            .andExpect(jsonPath("$.data.status").value("QUEUED"));

        mockMvc.perform(post("/api/v1/agent-registry/EXECUTION_AGENT/messages")
                .cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"input":{"approvedAction":{}}}
                    """))
            .andExpect(status().isForbidden());
    }

    @Test
    void privateMemoryIsPersistentAndIsolatedBetweenAgents() {
        UUID memoryId = memory.storePrivate("CEO_AGENT", "LONG_TERM", "strategy",
            "Cobalt research insight", Map.of("finding", "Prefer verified, zero-capital opportunities"),
            OffsetDateTime.now().plusDays(2), "agent:CEO_AGENT");

        var ownerResults = memory.search("CEO_AGENT", "cobalt", null, 10);
        var otherAgentResults = memory.search("RESEARCH_AGENT", "cobalt", null, 10);

        assertThat(ownerResults).extracting(AgentMemoryService.MemoryRecord::id).contains(memoryId);
        assertThat(otherAgentResults).isEmpty();
    }

    @Test
    void expiredMemoryIsExcludedAndCanBePurged() {
        UUID memoryId = memory.storePrivate("LEARNING_AGENT", "SHORT_TERM", "execution",
            "Temporary violet lesson", Map.of("lesson", "This record should expire"),
            OffsetDateTime.now().plusDays(1), "agent:LEARNING_AGENT");
        jdbc.update("UPDATE aic_agent_memories SET expires_at=now()-interval '1 second' WHERE id=?", memoryId);

        assertThat(memory.search("LEARNING_AGENT", "violet", null, 10)).isEmpty();
        assertThat(memory.deleteExpiredMemories()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_agent_memories WHERE id=?",
            Integer.class, memoryId)).isZero();
    }

    @Test
    void ownerApiInvokesRegisteredMemoryToolsThroughThePolicyGate() throws Exception {
        Cookie session = new Cookie("AIC_SESSION", jwt.issue("owner@aic.test", 3600));
        mockMvc.perform(post("/api/v1/agent-registry/CEO_AGENT/tools/memory.store")
                .cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"input":{"memoryType":"AGENT_SPECIFIC","summary":"API registry memory",
                    "content":{"note":"Stored through a controlled tool"}}}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.result.memoryId").isNotEmpty());

        mockMvc.perform(get("/api/v1/agent-registry/CEO_AGENT/memory")
                .cookie(session).param("query", "registry"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].summary").value("API registry memory"));
    }

    @Test
    void toolRegistryEnforcesAgentAllowlistAndPermissionGrants() {
        var ceoTools = tools.listAvailableForAgent("CEO_AGENT");

        assertThat(ceoTools).extracting(AgentToolRegistryService.ToolDefinition::toolKey)
            .containsExactlyInAnyOrder("memory.search", "memory.store");
        assertThatThrownBy(() -> tools.requireAllowed("CEO_AGENT", "opportunity.read"))
            .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> tools.requireAllowed("EXECUTION_AGENT", "memory.search"))
            .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void registeredMemoryToolsInvokeOnlyWithinTheAgentContext() {
        Object stored = invocation.invoke("CEO_AGENT", "memory.store", Map.of(
            "memoryType", "AGENT_SPECIFIC",
            "namespace", "tools",
            "summary", "Indigo invocation memory",
            "content", Map.of("note", "Tool registry successfully persisted this memory")
        ));
        assertThat(stored).isInstanceOf(Map.class);

        Object results = invocation.invoke("CEO_AGENT", "memory.search", Map.of("query", "indigo"));
        assertThat(results.toString()).contains("Indigo invocation memory");
        assertThatThrownBy(() -> invocation.invoke("CEO_AGENT", "opportunity.read", Map.of("opportunityId", UUID.randomUUID().toString())))
            .isInstanceOf(ResponseStatusException.class);
    }
}
