package com.aic.core.finance.api;

import com.aic.core.finance.domain.ProfitCalculator;
import com.aic.core.system.application.AuditService;
import com.aic.core.notifications.application.NotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/finance")
public class FinanceController {
    public record IncomeRequest(UUID projectId, UUID opportunityId, @NotBlank String sourceName,
        String description, @PositiveOrZero BigDecimal amount, @NotBlank String currency,
        @NotBlank String status, String externalReference) {}
    public record ExpenseRequest(UUID projectId, @NotBlank String category, String description,
        @PositiveOrZero BigDecimal amount, @NotBlank String currency) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;
    private final ProfitCalculator calculator = new ProfitCalculator();

    public FinanceController(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc; this.audit = audit; this.notifications = notifications;
    }

    @GetMapping("/summary")
    public Map<String,Object> summary() {
        var income = jdbc.queryForList("""
            SELECT currency,
              COALESCE(SUM(amount) FILTER (WHERE status IN ('RECEIVED','WALLET_RECEIVED')),0) AS realized_income,
              COALESCE(SUM(amount) FILTER (WHERE status IN ('CONFIRMED','PAID_OUT','WITHDRAWAL_REQUESTED')),0) AS pending_income,
              COALESCE(SUM(amount) FILTER (WHERE status IN ('ESTIMATED','EARNED_UNCONFIRMED')),0) AS estimated_income
            FROM aic_income_records GROUP BY currency ORDER BY currency
            """);
        var expenses = jdbc.queryForList("SELECT currency, COALESCE(SUM(amount),0) AS total_expenses FROM aic_expense_records GROUP BY currency ORDER BY currency");
        return Map.of("incomeByCurrency", income, "expensesByCurrency", expenses,
            "note", "Currencies are not combined. Net realized profit is calculated only from RECEIVED income minus expenses in the same currency.");
    }

    @GetMapping("/income")
    public Map<String,Object> income() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_income_records ORDER BY created_at DESC LIMIT 300"));
    }

    @PostMapping("/income")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createIncome(@Valid @RequestBody IncomeRequest request, Authentication auth) {
        String status = request.status().toUpperCase();
        if (!java.util.Set.of("ESTIMATED","EARNED_UNCONFIRMED","CONFIRMED","WITHDRAWAL_REQUESTED","PAID_OUT","RECEIVED","WALLET_RECEIVED","DISPUTED").contains(status))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid income status");
        if ("RECEIVED".equals(status) || "WALLET_RECEIVED".equals(status))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Realized income requires an expected, evidenced payment");
        if (request.amount() == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "amount is required");
        UUID id = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO aic_income_records(id,project_id,opportunity_id,source_name,description,amount,currency,status,external_reference,received_at)
            VALUES (?,?,?,?,?,?,?,?,?,CASE WHEN ? IN ('RECEIVED','WALLET_RECEIVED') THEN now() ELSE NULL END)
            """, id, request.projectId(), request.opportunityId(), request.sourceName(), request.description(),
            request.amount(), request.currency().toUpperCase(), status, request.externalReference(), status);
        audit.record(auth.getName(), "INCOME_RECORDED", "INCOME", id,
            Map.of("amount", request.amount().toPlainString(), "currency", request.currency(), "status", status));
        if ("RECEIVED".equals(status) || "WALLET_RECEIVED".equals(status)) {
            notifications.notifyOwner("AIC income received: " + request.amount().toPlainString() + " " + request.currency(),
                "AIC recorded realized income.\n\nSource: " + request.sourceName()
                    + "\nAmount: " + request.amount().toPlainString() + " " + request.currency()
                    + "\nRecord ID: " + id + "\nThis is a ledger entry; verify the supporting payment evidence.");
        }
        return jdbc.queryForMap("SELECT * FROM aic_income_records WHERE id=?", id);
    }

    @GetMapping("/expenses")
    public Map<String,Object> expenses() {
        return Map.of("data", jdbc.queryForList("SELECT * FROM aic_expense_records ORDER BY expense_date DESC LIMIT 300"));
    }

    @PostMapping("/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createExpense(@Valid @RequestBody ExpenseRequest request, Authentication auth) {
        if (request.amount() == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "amount is required");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO aic_expense_records(id,project_id,category,description,amount,currency) VALUES (?,?,?,?,?,?)",
            id, request.projectId(), request.category(), request.description(), request.amount(), request.currency().toUpperCase());
        audit.record(auth.getName(), "EXPENSE_RECORDED", "EXPENSE", id,
            Map.of("amount", request.amount().toPlainString(), "currency", request.currency()));
        return jdbc.queryForMap("SELECT * FROM aic_expense_records WHERE id=?", id);
    }

    @GetMapping("/profit-calculation")
    public Map<String,Object> calculate(@RequestParam BigDecimal revenue, @RequestParam BigDecimal costs,
                                         @RequestParam BigDecimal fees, @RequestParam(defaultValue="0") long hours) {
        var result = calculator.calculate(revenue, costs, fees);
        return Map.of("revenue", result.revenue(), "operatingCosts", result.operatingCosts(), "fees", result.fees(),
            "netProfit", result.netProfit(), "hourlyProfit", calculator.hourlyProfit(result.netProfit(), hours));
    }
}
