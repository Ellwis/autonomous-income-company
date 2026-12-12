package com.aic.core.business;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.BigInteger;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {"aic.environment=test", "aic.security.enabled=true", "aic.demo-mode=true", "aic.execution-enabled=false", "aic.mfa-required=false", "aic.task-poll-interval-ms=3600000", "aic.task-recovery-interval-ms=3600000"})
@AutoConfigureMockMvc @Transactional
class IncomeWorkflowIntegrationTest {
    @Autowired MockMvc mvc; @Autowired ObjectMapper mapper; @Autowired JdbcTemplate jdbc;
    @Test
    void newWorkflowReadEndpointsRejectAnonymousUsers() throws Exception {
        mvc.perform(get("/api/v1/opportunity-sources")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/finance/payments")).andExpect(status().isForbidden());
    }
    private UUID opportunity(String status) {
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO aic_opportunities(id,title,description,source_name,status) VALUES (?,?,?,'TEST',?)", id,"Test opportunity","A validated opportunity with enough description for workflow testing.",status);
        return id;
    }
    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void evidenceMustBeRecordedAndExplicitlyReviewed() throws Exception {
        UUID op=opportunity("DISCOVERED");
        MvcResult added=mvc.perform(post("/api/v1/opportunities/{id}/evidence",op).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("evidenceType","PAYOUT_PROOF","sourceName","Official payout page","sourceUrl","https://example.com/payout","excerpt","Official documentation describes the payout schedule and thresholds.")))).andExpect(status().isCreated()).andReturn();
        UUID evidence=UUID.fromString(mapper.readTree(added.getResponse().getContentAsString()).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT verification_status FROM aic_opportunity_evidence WHERE id=?",String.class,evidence)).isEqualTo("UNVERIFIED");
        mvc.perform(post("/api/v1/opportunity-evidence/{id}/decision",evidence).contentType(MediaType.APPLICATION_JSON).content("{\"verified\":true,\"note\":\"Reviewed against the official source and independent payout evidence.\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT verification_status FROM aic_opportunity_evidence WHERE id=?",String.class,evidence)).isEqualTo("VERIFIED");
    }
    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void executionIsApprovalGatedAndOnlyRunsDryRun() throws Exception {
        UUID op=opportunity("TESTED"); String key="exec:"+UUID.randomUUID();
        String planPayload=mapper.writeValueAsString(Map.of("opportunityId",op,"actionType","DELIVER_DRAFT","adapterKey","EXTERNAL_PLATFORM","input",Map.of("draftId","draft-1"),"idempotencyKey",key));
        MvcResult created=mvc.perform(post("/api/v1/execution-plans").contentType(MediaType.APPLICATION_JSON).content(planPayload)).andExpect(status().isCreated()).andReturn();
        UUID id=UUID.fromString(mapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
        MvcResult duplicate=mvc.perform(post("/api/v1/execution-plans").contentType(MediaType.APPLICATION_JSON).content(planPayload)).andExpect(status().isCreated()).andReturn();
        assertThat(mapper.readTree(duplicate.getResponse().getContentAsString()).get("id").asText()).isEqualTo(id.toString());
        String conflictingPayload=mapper.writeValueAsString(Map.of("opportunityId",op,"actionType","DIFFERENT_ACTION","adapterKey","EXTERNAL_PLATFORM","input",Map.of("draftId","draft-1"),"idempotencyKey",key));
        mvc.perform(post("/api/v1/execution-plans").contentType(MediaType.APPLICATION_JSON).content(conflictingPayload)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/execution-plans/{id}/run",id)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/execution-plans/{id}/approve",id).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Approved for a non-side-effecting dry run only.\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/execution-plans/{id}/run",id)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM aic_execution_plans WHERE id=?",String.class,id)).isEqualTo("DRY_RUN_COMPLETED");
        assertThat(jdbc.queryForObject("SELECT side_effects_performed FROM aic_execution_plans WHERE id=?",Boolean.class,id)).isFalse();
        mvc.perform(post("/api/v1/execution-plans/{id}/run",id)).andExpect(status().isOk());
    }
    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void paymentIsNotRealizedIncomeUntilEvidenceBackedReceive() throws Exception {
        UUID op=opportunity("APPROVED"); String key="payment:"+UUID.randomUUID();
        String payload=mapper.writeValueAsString(Map.of("opportunityId",op,"provider","MANUAL_BANK_TRANSFER","amount",new BigDecimal("45.50"),"currency","USD","idempotencyKey",key));
        MvcResult created=mvc.perform(post("/api/v1/finance/payments").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isCreated()).andReturn();
        UUID id=UUID.fromString(mapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_income_records WHERE opportunity_id=?",Integer.class,op)).isZero();
        mvc.perform(post("/api/v1/finance/payments").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("opportunityId",op,"provider","MANUAL_BANK_TRANSFER","amount",new BigDecimal("46.50"),"currency","USD","idempotencyKey",key)))).andExpect(status().isConflict());
        String receipt="{\"providerReference\":\"bank-ref-unique-01\",\"evidenceUrl\":\"https://example.com/receipt/1\",\"evidenceNote\":\"Bank receipt independently checked against the incoming transfer.\"}";
        mvc.perform(post("/api/v1/finance/payments/{id}/receive",id).contentType(MediaType.APPLICATION_JSON).content(receipt)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/finance/payments/{id}/receive",id).contentType(MediaType.APPLICATION_JSON).content(receipt)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_income_records WHERE opportunity_id=? AND status='RECEIVED'",Integer.class,op)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_payment_records WHERE id=?",String.class,id)).isEqualTo("RECEIVED");
    }
    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void learningUsesRecordedOutcomesAndOnlyCreatesRecommendations() throws Exception {
        for(int i=0;i<3;i++) mvc.perform(post("/api/v1/agents/learning/outcomes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("agentKey","RESEARCH_AGENT","outcomeType","FAILURE","actualResult","The research output missed independent payout evidence and required a manual correction.","qualityScore",25,"ownerFeedback","Require source links and independently verified payout evidence.")))).andExpect(status().isCreated());
        MvcResult review=mvc.perform(post("/api/v1/agents/learning/review")).andExpect(status().isOk()).andReturn();
        JsonNode body=mapper.readTree(review.getResponse().getContentAsString());
        assertThat(body.get("recommendationsCreated").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_optimization_recommendations WHERE agent_key='RESEARCH_AGENT' AND status='PROPOSED'",Integer.class)).isGreaterThanOrEqualTo(1);
        MvcResult repeatedReview=mvc.perform(post("/api/v1/agents/learning/review")).andExpect(status().isOk()).andReturn();
        assertThat(mapper.readTree(repeatedReview.getResponse().getContentAsString()).get("recommendationsCreated").asInt()).isZero();
    }

    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void learningAutomaticallyVersionsBoundedAgentBehaviorAfterEnoughEvidence() throws Exception {
        for (int i=0;i<5;i++) {
            mvc.perform(post("/api/v1/agents/learning/outcomes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of(
                "agentKey","STRATEGY_AGENT","outcomeType","FAILURE",
                "actualResult","The strategy ranked an attractive opportunity that failed country eligibility checks.",
                "qualityScore",35,"ownerFeedback","Require stronger eligibility and risk checks before ranking."))))
                .andExpect(status().isCreated());
        }
        MvcResult review=mvc.perform(post("/api/v1/agents/learning/review")).andExpect(status().isOk()).andReturn();
        assertThat(mapper.readTree(review.getResponse().getContentAsString()).get("profilesUpdated").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT profile_version FROM aic_agent_behavior_profiles WHERE agent_key='STRATEGY_AGENT'",Integer.class)).isEqualTo(1);
        MvcResult agent=mvc.perform(get("/api/v1/agent-registry/STRATEGY_AGENT")).andExpect(status().isOk()).andReturn();
        JsonNode profile=mapper.readTree(agent.getResponse().getContentAsString()).get("agent").get("config").get("learningProfile");
        assertThat(profile.get("profileVersion").asInt()).isEqualTo(1);
        assertThat(profile.get("strategyWeights").get("risk").asDouble()).isGreaterThan(0.35);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_agent_behavior_changes WHERE agent_key='STRATEGY_AGENT'",Integer.class)).isEqualTo(1);
    }

    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void walletOwnershipMustBeVerifiedWithOneTimeMetaMaskSignature() throws Exception {
        var keyPair=org.web3j.crypto.ECKeyPair.create(new BigInteger("123456789012345678901234567890123456789"));
        String address="0x"+org.web3j.crypto.Keys.getAddress(keyPair.getPublicKey());
        MvcResult challenge=mvc.perform(post("/api/v1/wallet/challenge").contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(Map.of("walletAddress",address))))
            .andExpect(status().isOk()).andReturn();
        JsonNode challengeBody=mapper.readTree(challenge.getResponse().getContentAsString());
        String message=challengeBody.get("message").asText();
        var signature=org.web3j.crypto.Sign.signPrefixedMessage(message.getBytes(java.nio.charset.StandardCharsets.UTF_8),keyPair);
        byte[] signatureBytes=new byte[65];
        System.arraycopy(signature.getR(),0,signatureBytes,0,32);
        System.arraycopy(signature.getS(),0,signatureBytes,32,32);
        signatureBytes[64]=signature.getV()[0];
        String signatureHex=org.web3j.utils.Numeric.toHexString(signatureBytes);
        String verifyPayload=mapper.writeValueAsString(Map.of("challengeId",challengeBody.get("challengeId").asText(),
            "walletAddress",address,"signature",signatureHex,"chainId",11155111,"networkName","Sepolia Testnet","nativeSymbol","ETH"));
        mvc.perform(post("/api/v1/wallet/verify").contentType(MediaType.APPLICATION_JSON).content(verifyPayload)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT ownership_verified_at IS NOT NULL FROM aic_wallet_config WHERE id=1",Boolean.class)).isTrue();
        mvc.perform(post("/api/v1/wallet/verify").contentType(MediaType.APPLICATION_JSON).content(verifyPayload)).andExpect(status().isGone());
    }

    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void walletTransferPlanCannotBeCreatedWithoutVerifiedMetaMaskWallet() throws Exception {
        UUID projectId=UUID.randomUUID();
        jdbc.update("INSERT INTO aic_projects(id,client_name,title,description,contract_amount,currency,status) VALUES (?,'Test Client','Test Project','Project for wallet transfer approval.',100,'USD','ACTIVE')",projectId);
        String payload=mapper.writeValueAsString(Map.of("projectId",projectId,"actionType","WALLET_NATIVE_TRANSFER","adapterKey","METAMASK",
            "input",Map.of("toAddress","0x1111111111111111111111111111111111111111","amountWei","100000000000000000","chainId",11155111),"idempotencyKey","wallet-plan-test-"+UUID.randomUUID()));
        mvc.perform(post("/api/v1/execution-plans").contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isConflict());
        jdbc.update("INSERT INTO aic_wallet_config(id,wallet_address,chain_id,network_name,native_symbol,ownership_verified_at,wallet_provider) VALUES (1,'0x1111111111111111111111111111111111111111',11155111,'Sepolia','ETH',now(),'METAMASK') ON CONFLICT(id) DO UPDATE SET wallet_address=EXCLUDED.wallet_address,chain_id=EXCLUDED.chain_id,ownership_verified_at=now(),wallet_provider='METAMASK'");
        String approvedPayload=mapper.writeValueAsString(Map.of("projectId",projectId,"actionType","WALLET_NATIVE_TRANSFER","adapterKey","METAMASK",
            "input",Map.of("toAddress","0x2222222222222222222222222222222222222222","amountWei","100000000000000000","chainId",11155111),"idempotencyKey","wallet-approved-"+UUID.randomUUID()));
        MvcResult created=mvc.perform(post("/api/v1/execution-plans").contentType(MediaType.APPLICATION_JSON).content(approvedPayload)).andExpect(status().isCreated()).andReturn();
        UUID planId=UUID.fromString(mapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT dry_run FROM aic_execution_plans WHERE id=?",Boolean.class,planId)).isFalse();
        mvc.perform(post("/api/v1/execution-plans/{id}/approve",planId).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Approved for this exact native transfer; MetaMask confirmation remains required.\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/execution-plans/{id}/run",planId)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/execution-plans/{id}/submit",planId).contentType(MediaType.APPLICATION_JSON)
            .content("{\"txHash\":\"0x"+"a".repeat(64)+"\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM aic_execution_plans WHERE id=?",String.class,planId)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT side_effects_performed FROM aic_execution_plans WHERE id=?",Boolean.class,planId)).isFalse();
    }

    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void incomingMetaMaskTransactionCanBeRecognizedAsRealizedIncomeOnlyOnce() throws Exception {
        UUID txId=UUID.randomUUID();
        jdbc.update("INSERT INTO aic_wallet_config(id,wallet_address,chain_id,network_name,native_symbol,ownership_verified_at,wallet_provider) VALUES (1,'0x1111111111111111111111111111111111111111',11155111,'Sepolia','ETH',now(),'METAMASK') ON CONFLICT(id) DO UPDATE SET wallet_address=EXCLUDED.wallet_address,chain_id=EXCLUDED.chain_id,ownership_verified_at=now(),wallet_provider='METAMASK'");
        jdbc.update("INSERT INTO aic_blockchain_transactions(id,chain_id,tx_hash,log_index,from_address,to_address,asset_symbol,amount,block_number,status) VALUES (?,11155111,'0x"+"a".repeat(64)+"',0,'0x2222222222222222222222222222222222222222','0x1111111111111111111111111111111111111111','ETH',0.25,100,'DETECTED')",txId);
        mvc.perform(post("/api/v1/wallet/transactions/{id}/recognize-income",txId).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/wallet/transactions/{id}/recognize-income",txId).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aic_income_records WHERE source_name='METAMASK'",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM aic_blockchain_transactions WHERE id=?",String.class,txId)).isEqualTo("INCOME_RECORDED");
    }

    @Test @WithMockUser(username="owner@aic.test",roles="OWNER")
    void sourceCannotBeEnabledWithoutApprovedTermsDecision() throws Exception {
        mvc.perform(put("/api/v1/opportunity-sources/ARBEITNOW/policy").contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true,\"termsDecision\":\"PENDING\",\"note\":\"Terms review is incomplete.\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT enabled FROM aic_opportunity_sources WHERE source_key='ARBEITNOW'",Boolean.class)).isFalse();
        mvc.perform(put("/api/v1/opportunity-sources/ARBEITNOW/policy").contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true,\"termsDecision\":\"APPROVED\",\"note\":\"Commercial terms reviewed and accepted.\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT enabled FROM aic_opportunity_sources WHERE source_key='ARBEITNOW'",Boolean.class)).isTrue();
    }
}
