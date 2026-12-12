package com.aic.core.autonomy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SourceAdmissionService {
    private static final List<String> CRITERIA=List.of("automation","zero_capital","lawful_payout","payout_proof","positive_net");
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final String country;
    public SourceAdmissionService(JdbcTemplate db,ObjectMapper mapper,@Value("${OWNER_COUNTRY:}") String country) {
        this.db=db; this.mapper=mapper; this.country=country.trim().toUpperCase(Locale.ROOT);
    }
    public String country(){return country.matches("[A-Z]{2}")?country:"";}
    public List<Map<String,Object>> report(){
        return db.queryForList("SELECT *,evidence::text AS evidence_json,reviewed_at >= now()-interval '30 days' AS fresh FROM aic_source_admission ORDER BY rank")
          .stream().map(this::evaluate).toList();
    }
    Map<String,Object> evaluate(Map<String,Object> source){
        List<String> reasons=new ArrayList<>();
        if(country().isBlank()||!country().equals(source.get("owner_country"))) reasons.add("COUNTRY_NOT_VERIFIED");
        if(!Boolean.TRUE.equals(source.get("fresh"))) reasons.add("EVIDENCE_EXPIRED");
        try {
            var evidence=mapper.readTree(String.valueOf(source.get("evidence_json")));
            for(String criterion:CRITERIA) {
                if(!"PASS".equals(source.get(criterion))) reasons.add(criterion.toUpperCase(Locale.ROOT)+"_NOT_PROVEN");
                var proof=evidence.path(criterion);
                if(!proof.isArray()||proof.isEmpty()||!proof.get(0).asText().startsWith("https://"))
                    reasons.add(criterion.toUpperCase(Locale.ROOT)+"_EVIDENCE_MISSING");
            }
        } catch(Exception ex){reasons.add("EVIDENCE_INVALID");}
        var revenue=(BigDecimal)source.get("expected_revenue_usd");
        var cost=(BigDecimal)source.get("expected_cost_usd");
        if(revenue==null||cost==null||revenue.compareTo(cost)<=0) reasons.add("POSITIVE_NET_NOT_ESTABLISHED");
        var report=new LinkedHashMap<>(source);
        report.remove("evidence");
        report.put("admissionDecision",reasons.isEmpty()?"QUALIFIED":"REJECTED");
        report.put("reasons",reasons);
        report.put("executable",false); // no connector implemented or activated in Phase 0/1.
        return report;
    }
    public boolean killed(){return Boolean.TRUE.equals(db.queryForObject("SELECT kill_switch FROM aic_autonomy_controls WHERE id=1",Boolean.class));}
}
