package com.aic.core.autonomy;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties={"OWNER_COUNTRY=IR","aic.environment=test","aic.scout.scheduler-enabled=false"})
class SourceAdmissionIntegrationTest {
    @Autowired SourceAdmissionService gate;
    @Autowired AutonomyReport report;
    @Autowired JdbcTemplate db;
    @Test void allResearchCandidatesAreRejectedAndInactive(){
        var entries=gate.report();
        assertThat(entries).hasSize(12).allSatisfy(row->{
            assertThat(row.get("admissionDecision")).isEqualTo("REJECTED");
            assertThat(row.get("executable")).isEqualTo(false);
            assertThat(row.get("activated")).isEqualTo(false);
        });
        assertThat(report.report().get("executionEnabled")).isEqualTo(false);
        assertThat(gate.killed()).isTrue();
    }
    @Test void gateFailsClosedOnMissingEvidenceEvenIfFlagsSayPass(){
        var row=new java.util.HashMap<String,Object>();
        row.put("owner_country","IR");row.put("fresh",true);
        for(String criterion:java.util.List.of("automation","zero_capital","lawful_payout","payout_proof","positive_net"))row.put(criterion,"PASS");
        row.put("expected_revenue_usd",new java.math.BigDecimal("1"));
        row.put("expected_cost_usd",new java.math.BigDecimal("0.01"));
        row.put("evidence_json","{}");
        assertThat(gate.evaluate(row).get("admissionDecision")).isEqualTo("REJECTED");
    }
}
