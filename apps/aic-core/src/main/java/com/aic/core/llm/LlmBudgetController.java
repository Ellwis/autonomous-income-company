package com.aic.core.llm;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** The trusted gateway reserves maximum usage before a provider call. Unknown charges remain reserved. */
@RestController
@RequestMapping("/internal/llm")
public class LlmBudgetController {
    record Reserve(UUID id, UUID taskId, String model, int inputTokens, int outputTokens) {}
    record Settle(Integer inputTokens, Integer outputTokens) {}
    private final JdbcTemplate db;
    private final String token, model, inputPrice, outputPrice;
    private final BigDecimal dailyCap, taskCap;
    private final int dailyTokens, taskTokens, maxInput, maxOutput;
    public LlmBudgetController(JdbcTemplate db,
      @Value("${aic.agent-runtime-token:}") String token,
      @Value("${LLM_DEFAULT_MODEL:}") String model,
      @Value("${LLM_INPUT_USD_PER_MILLION:}") String inputPrice,
      @Value("${LLM_OUTPUT_USD_PER_MILLION:}") String outputPrice,
      @Value("${LLM_DAILY_BUDGET_USD:0}") BigDecimal dailyCap,
      @Value("${LLM_TASK_BUDGET_USD:0}") BigDecimal taskCap,
      @Value("${LLM_DAILY_TOKEN_CAP:0}") int dailyTokens,
      @Value("${MAX_LLM_TOKENS_PER_TASK:0}") int taskTokens,
      @Value("${LLM_MAX_INPUT_TOKENS:8000}") int maxInput,
      @Value("${LLM_MAX_OUTPUT_TOKENS:2000}") int maxOutput) {
        this.db=db; this.token=token; this.model=model; this.inputPrice=inputPrice; this.outputPrice=outputPrice;
        this.dailyCap=dailyCap; this.taskCap=taskCap; this.dailyTokens=dailyTokens; this.taskTokens=taskTokens;
        this.maxInput=maxInput; this.maxOutput=maxOutput;
    }
    private void authenticate(String supplied) {
        if (token.isBlank() || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
            (supplied == null ? "" : supplied).getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Gateway authentication required");
    }
    private BigDecimal price(String value) {
        try {
            BigDecimal p = new BigDecimal(value);
            if (p.signum()<0 || p.scale()>9 || p.precision()>18) throw new NumberFormatException();
            return p;
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "LLM price not configured");
        }
    }
    private BigDecimal cost(int in, int out, BigDecimal ip, BigDecimal op) {
        return ip.multiply(BigDecimal.valueOf(in)).add(op.multiply(BigDecimal.valueOf(out)))
          .divide(BigDecimal.valueOf(1_000_000), 12, RoundingMode.UP);
    }
    private void lock() {
        db.query("SELECT pg_advisory_xact_lock(7461832901)", rs -> {});
    }
    private void check(String condition, Object arg, BigDecimal cap, int tokenCap, BigDecimal amount, long tokens) {
        Map<String,Object> sum = db.queryForMap("SELECT COALESCE(sum(COALESCE(actual_usd,reserved_usd)),0) usd, "
          + "COALESCE(sum(COALESCE(input_tokens,reserved_input_tokens)::bigint+COALESCE(output_tokens,reserved_output_tokens)),0) tokens "
          + "FROM aic_llm_usage WHERE " + condition, arg);
        if (((BigDecimal)sum.get("usd")).add(amount).compareTo(cap)>0 ||
            ((Number)sum.get("tokens")).longValue()+tokens>tokenCap)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "LLM budget exhausted");
    }
    @PostMapping("/reserve") @Transactional
    public Map<String,Object> reserve(@RequestHeader(value="X-AIC-Service-Token",required=false) String supplied,
                                      @RequestBody Reserve r) {
        authenticate(supplied);
        if (r.id()==null || r.taskId()==null || model.isBlank() || !model.equals(r.model()) ||
            r.inputTokens()<=0 || r.outputTokens()<=0 || r.inputTokens()>maxInput || r.outputTokens()>maxOutput ||
            dailyTokens<=0 || taskTokens<=0 || dailyCap.signum()<0 || taskCap.signum()<0)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "LLM limits or model unavailable");
        var ip=price(inputPrice); var op=price(outputPrice);
        var amount=cost(r.inputTokens(),r.outputTokens(),ip,op);
        lock();
        if (Boolean.TRUE.equals(db.queryForObject("SELECT kill_switch FROM aic_autonomy_controls WHERE id=1",Boolean.class)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Global kill switch active");
        if (!db.queryForList("SELECT id FROM aic_llm_usage WHERE input_tokens>reserved_input_tokens OR output_tokens>reserved_output_tokens LIMIT 1").isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Provider usage exceeded reservation; reconcile before further calls");
        if (!db.queryForList("SELECT id FROM aic_llm_usage WHERE id=?",r.id()).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reservation already exists");
        long tokens=(long)r.inputTokens()+r.outputTokens();
        check("created_at >= ?", java.sql.Timestamp.from(java.time.LocalDate.now(java.time.ZoneOffset.UTC).atStartOfDay().toInstant(java.time.ZoneOffset.UTC)), dailyCap,dailyTokens,amount,tokens);
        check("task_id = ?",r.taskId(),taskCap,taskTokens,amount,tokens);
        db.update("INSERT INTO aic_llm_usage(id,task_id,model,reserved_input_tokens,reserved_output_tokens,input_price_per_million,output_price_per_million,reserved_usd) VALUES (?,?,?,?,?,?,?,?)",
            r.id(),r.taskId(),model,r.inputTokens(),r.outputTokens(),ip,op,amount);
        return Map.of("reserved",true,"reservationId",r.id());
    }
    @PostMapping("/{id}/settle") @Transactional
    public Map<String,Object> settle(@RequestHeader(value="X-AIC-Service-Token",required=false) String supplied,
                                     @PathVariable UUID id,@RequestBody Settle result) {
        authenticate(supplied);
        lock();
        var rows=db.queryForList("SELECT * FROM aic_llm_usage WHERE id=? FOR UPDATE",id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row=rows.getFirst();
        if (!"RESERVED".equals(row.get("status"))) return Map.of("status",row.get("status"));
        if (result.inputTokens()==null || result.outputTokens()==null || result.inputTokens()<0 || result.outputTokens()<0) {
            db.update("UPDATE aic_llm_usage SET status='UNKNOWN',settled_at=now() WHERE id=?",id);
            return Map.of("status","UNKNOWN");
        }
        BigDecimal actual=cost(result.inputTokens(),result.outputTokens(),(BigDecimal)row.get("input_price_per_million"),(BigDecimal)row.get("output_price_per_million"));
        db.update("UPDATE aic_llm_usage SET input_tokens=?,output_tokens=?,actual_usd=?,status='CONFIRMED',settled_at=now() WHERE id=?",
            result.inputTokens(),result.outputTokens(),actual,id);
        return Map.of("status","CONFIRMED","actualUsd",actual);
    }
}
