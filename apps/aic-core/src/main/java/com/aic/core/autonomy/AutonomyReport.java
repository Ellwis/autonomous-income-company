package com.aic.core.autonomy;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AutonomyReport {
    private final JdbcTemplate db;
    private final SourceAdmissionService admission;
    public AutonomyReport(JdbcTemplate db,SourceAdmissionService admission){this.db=db;this.admission=admission;}
    private Map<String,Object> period(String period){
        String start="date_trunc('"+period+"',now())";
        var received=db.queryForObject("SELECT COALESCE(sum(matched_received_usd),0) FROM aic_income_records WHERE matched_payment_verified_at IS NOT NULL AND received_at >= "+start,BigDecimal.class);
        var expenses=db.queryForObject("SELECT COALESCE(sum(amount),0) FROM aic_expense_records WHERE currency='USD' AND expense_date >= "+start,BigDecimal.class);
        var llm=db.queryForMap("SELECT COALESCE(sum(actual_usd),0) AS calculated_cost,COALESCE(sum(reserved_usd) FILTER(WHERE actual_usd IS NULL),0) AS unresolved_cost, count(*) FILTER(WHERE actual_usd IS NULL) AS unresolved_calls FROM aic_llm_usage WHERE created_at >= "+start);
        var net=received.subtract(expenses).subtract((BigDecimal)llm.get("calculated_cost"));
        return Map.of("verifiedReceivedUsd",received,"recordedExpensesUsd",expenses,"llmCalculatedUsd",llm.get("calculated_cost"),"llmUnresolvedUsd",llm.get("unresolved_cost"),"llmUnresolvedCalls",llm.get("unresolved_calls"),"netOfKnownCostsUsd",net);
    }
    public Map<String,Object> report(){
        var result=new LinkedHashMap<String,Object>();
        result.put("killSwitch",admission.killed());
        result.put("ownerCountry",admission.country());
        result.put("executionEnabled",false);
        result.put("today",period("day")); result.put("month",period("month"));
        result.put("sources",admission.report());
        result.put("sourceProfit",List.of());
        result.put("needsYou",List.of());
        result.put("activity",db.queryForList("SELECT task_type,status,created_at FROM aic_agent_tasks ORDER BY created_at DESC LIMIT 20"));
        result.put("scout",db.queryForList("SELECT status,mode,error_summary,started_at,completed_at FROM aic_scout_runs ORDER BY started_at DESC LIMIT 1"));
        result.put("unattributed",db.queryForObject("SELECT count(*) FROM aic_blockchain_transactions WHERE attribution_status<>'MATCHED'",Long.class));
        result.put("note","No executable source. Legacy/unmatched receipts are excluded. Hosting, fees, unconverted expenses and unresolved LLM bills are not assumed zero.");
        return result;
    }
}
