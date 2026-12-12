package com.aic.core.llm;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties={"aic.environment=test","aic.scout.scheduler-enabled=false","aic.execution-enabled=false",
"aic.agent-runtime-token=local-test-token","LLM_DEFAULT_MODEL=test-model","LLM_INPUT_USD_PER_MILLION=1","LLM_OUTPUT_USD_PER_MILLION=2",
"LLM_DAILY_BUDGET_USD=0.01","LLM_TASK_BUDGET_USD=0.002","LLM_DAILY_TOKEN_CAP=3000","MAX_LLM_TOKENS_PER_TASK=1000"})
@Transactional
class LlmBudgetIntegrationTest {
    @Autowired LlmBudgetController gateway;
    @Autowired JdbcTemplate db;
    @BeforeEach void allowCalls(){db.update("UPDATE aic_autonomy_controls SET kill_switch=FALSE WHERE id=1");}
    @Test void reservationAndSettlementAreBoundedAndIdempotent() {
        UUID task=UUID.randomUUID(), id=UUID.randomUUID();
        var req=new LlmBudgetController.Reserve(id,task,"test-model",400,400);
        assertThatThrownBy(()->gateway.reserve("wrong",req)).isInstanceOf(ResponseStatusException.class);
        assertThat(gateway.reserve("local-test-token",req).get("reserved")).isEqualTo(true);
        assertThatThrownBy(()->gateway.reserve("local-test-token",req)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->gateway.reserve("local-test-token",new LlmBudgetController.Reserve(UUID.randomUUID(),task,"test-model",400,400))).isInstanceOf(ResponseStatusException.class);
        gateway.settle("local-test-token",id,new LlmBudgetController.Settle(100,100));
        gateway.settle("local-test-token",id,new LlmBudgetController.Settle(0,0));
        assertThat(db.queryForObject("SELECT actual_usd FROM aic_llm_usage WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("0.0003");
    }
    @Test void unknownUsageRemainsReservedAndDailyTokenCapIsEnforced() {
        for(int i=0;i<3;i++){
            UUID id=UUID.randomUUID();
            gateway.reserve("local-test-token",new LlmBudgetController.Reserve(id,UUID.randomUUID(),"test-model",500,500));
            gateway.settle("local-test-token",id,new LlmBudgetController.Settle(null,null));
        }
        assertThatThrownBy(()->gateway.reserve("local-test-token",new LlmBudgetController.Reserve(UUID.randomUUID(),UUID.randomUUID(),"test-model",1,1))).isInstanceOf(ResponseStatusException.class);
    }
    @Test void killSwitchBlocksNewReservations(){
        db.update("UPDATE aic_autonomy_controls SET kill_switch=TRUE WHERE id=1");
        assertThatThrownBy(()->gateway.reserve("local-test-token",new LlmBudgetController.Reserve(UUID.randomUUID(),UUID.randomUUID(),"test-model",100,100))).isInstanceOf(ResponseStatusException.class);
    }
}
