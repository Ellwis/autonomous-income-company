package com.aic.core.opportunities.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aic.core.agents.application.AgentRuntimeClient;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.when;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
    "aic.environment=test",
    "aic.demo-mode=true",
    "aic.execution-enabled=false",
    "aic.mfa-required=false"
})
@AutoConfigureMockMvc
@Transactional
class OpportunityLifecycleIntegrationTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;
    @MockBean private AgentRuntimeClient runtime;

    private Map<String,Object> researchPayload(String platform, int capitalRequired) {
        return Map.ofEntries(
            Map.entry("platformName", platform),
            Map.entry("officialTermsUrl", "https://example.test/terms"),
            Map.entry("payoutEvidenceUrl", "https://example.test/payout"),
            Map.entry("paymentMethod", "Escrow"),
            Map.entry("countryCode", "IR"),
            Map.entry("countryEligible", true),
            Map.entry("termsReviewed", true),
            Map.entry("automationPolicy", "MANUAL_ONLY"),
            Map.entry("capitalRequired", capitalRequired),
            Map.entry("riskScore", 20),
            Map.entry("notes", "Official client terms, payout and escrow rules reviewed for this integration test.")
        );
    }

    private Map<String,Object> verificationPayload(String reason) {
        return Map.of(
            "independentPaymentEvidence", true,
            "eligibilityConfirmed", true,
            "termsReviewed", true,
            "capitalFree", true,
            "riskScore", 20,
            "reason", reason
        );
    }

    @Test
    @WithMockUser(username = "owner@aic.test", roles = "OWNER")
    void opportunityMustPassResearchVerificationAndTestingBeforeOwnerAcceptance() throws Exception {
        UUID opportunityId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_opportunities(id,title,description,source_name,category,currency,budget_min,budget_max,status)
            VALUES (?,?,?,?,?,?,?,?, 'DISCOVERED')
            """, opportunityId, "Spring Boot API delivery", "Deliver a Java Spring Boot REST API with PostgreSQL and automated tests.",
            "MANUAL", "SOFTWARE_DEVELOPMENT", "USD", new BigDecimal("250"), new BigDecimal("500"));

        mockMvc.perform(post("/api/v1/opportunities/{id}/approval", opportunityId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("reason", "Try premature approval"))))
            .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/opportunities/{id}/research", opportunityId)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(researchPayload("Manual client lead", 0))))
            .andExpect(status().isCreated());

        for (String evidenceType : java.util.List.of("OFFICIAL_TERMS", "PAYOUT_PROOF", "ELIGIBILITY")) {
            jdbc.update("""
INSERT INTO aic_opportunity_evidence(id,opportunity_id,evidence_type,source_name,source_url,excerpt,verification_status,verification_note,verified_by,verified_at)
                VALUES (?,?,?,?,?,?,'VERIFIED','Evidence independently reviewed for integration test.','owner@aic.test',now())""",
                UUID.randomUUID(), opportunityId, evidenceType, "Official test source", "https://example.test/" + evidenceType.toLowerCase(),
                "Official source evidence supporting the opportunity verification gate.");
        }

        MvcResult verified = mockMvc.perform(post("/api/v1/opportunities/{id}/verify", opportunityId)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(
                    verificationPayload("Payout evidence, eligibility and zero-capital requirements were checked."))))
            .andExpect(status().isCreated()).andReturn();
        JsonNode verificationBody = mapper.readTree(verified.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(verificationBody.get("result").asText()).isEqualTo("VERIFIED");

        Map<String,Object> testPayload = Map.of(
            "testType", "SCOPE_REVIEW",
            "passed", true,
            "notes", "Scope, milestones and client acceptance criteria reviewed in a dry-run.",
            "actualCost", 0,
            "actualHours", 1.5
        );
        mockMvc.perform(post("/api/v1/opportunities/{id}/test", opportunityId)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(testPayload)))
            .andExpect(status().isCreated());

        jdbc.update("UPDATE aic_opportunities SET analysis_json='{}'::jsonb, proposal_draft='Reviewed test proposal' WHERE id=?",
            opportunityId);
        MvcResult approvalResponse = mockMvc.perform(post("/api/v1/opportunities/{id}/approval", opportunityId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("reason", "All manual gates reviewed by owner"))))
            .andExpect(status().isCreated()).andReturn();
        UUID approvalId = UUID.fromString(mapper.readTree(approvalResponse.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/approvals/{id}/decision", approvalId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("approved", true, "note", "Owner accepted the opportunity"))))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/opportunities/{id}/convert-to-project", opportunityId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("clientName", "Test Client"))))
            .andExpect(status().isCreated());
    }


    @Test
    @WithMockUser(username = "owner@aic.test", roles = "OWNER")
    void independentResearchStoresAttributedSourcesAsUnverifiedEvidence() throws Exception {
        UUID opportunityId=UUID.randomUUID();
        jdbc.update("INSERT INTO aic_opportunities(id,title,description,source_name,source_url,status) VALUES (?,?,?,'HIMALAYAS',?,'DISCOVERED')",
            opportunityId,"Java Spring Boot Developer","Build a Java Spring Boot REST API with PostgreSQL and Docker.","https://himalayas.app/jobs/example");
        when(runtime.researchOpportunity(anyMap())).thenReturn(Map.of(
            "status","COMPLETED","provider","TAVILY","query","official company payout and eligibility",
            "findings",java.util.List.of(Map.of("title","Official careers page","url","https://example.com/careers","content","The official careers page describes the Java developer contract role.")),
            "synthesis","Company identity found. Payment terms and Iran eligibility remain unknown.",
            "verificationStatus","UNVERIFIED","ownerReviewRequired",true));
        MvcResult result=mockMvc.perform(post("/api/v1/opportunities/{id}/research/auto",opportunityId)
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isOk()).andReturn();
        JsonNode body=mapper.readTree(result.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(body.get("evidenceAdded").asInt()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(body.get("ownerReviewRequired").asBoolean()).isTrue();
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT verification_status FROM aic_opportunity_evidence WHERE opportunity_id=?",String.class,opportunityId)).isEqualTo("UNVERIFIED");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_research_runs WHERE opportunity_id=?",Integer.class,opportunityId)).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = "owner@aic.test", roles = "OWNER")
    void verificationRejectsCapitalRequirementEvenWhenOtherChecksAreTrue() throws Exception {
        UUID opportunityId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_opportunities(id,title,description,source_name,status)
            VALUES (?,?,?,'MANUAL','DISCOVERED')
            """, opportunityId, "Capital required test", "A sufficiently long opportunity description for verification.");

        mockMvc.perform(post("/api/v1/opportunities/{id}/research", opportunityId)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(researchPayload("Test Source", 100))))
            .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/api/v1/opportunities/{id}/verify", opportunityId)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(
                    verificationPayload("All other evidence is present but capital is needed."))))
            .andExpect(status().isCreated()).andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(body.get("result").asText()).isEqualTo("REJECTED");
    }
}
