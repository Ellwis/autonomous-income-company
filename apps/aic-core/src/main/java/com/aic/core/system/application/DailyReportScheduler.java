package com.aic.core.system.application;

import com.aic.core.notifications.application.NotificationService;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DailyReportScheduler {
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;

    public DailyReportScheduler(JdbcTemplate jdbc, NotificationService notifications) {
        this.jdbc = jdbc; this.notifications = notifications;
    }

    @Scheduled(cron = "${aic.daily-report-cron:0 0 9 * * *}", zone = "${aic.timezone:UTC}")
    public void sendDailyReport() {
        Integer discovered = jdbc.queryForObject("SELECT count(*) FROM aic_opportunities WHERE created_at >= date_trunc('day',now())", Integer.class);
        Integer activeProjects = jdbc.queryForObject("SELECT count(*) FROM aic_projects WHERE status='ACTIVE'", Integer.class);
        Integer pendingTasks = jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE status IN ('QUEUED','RUNNING')", Integer.class);
        Integer failedTasks = jdbc.queryForObject("SELECT count(*) FROM aic_agent_tasks WHERE status='FAILED' AND created_at >= date_trunc('day',now())", Integer.class);
        Integer pendingApprovals = jdbc.queryForObject("SELECT count(*) FROM aic_approvals WHERE status='PENDING'", Integer.class);
        var incomes = jdbc.queryForList("""
            SELECT currency, COALESCE(SUM(amount) FILTER (WHERE status IN ('RECEIVED','WALLET_RECEIVED')),0) AS received,
              COALESCE(SUM(amount) FILTER (WHERE status IN ('CONFIRMED','PAID_OUT','WITHDRAWAL_REQUESTED')),0) AS pending,
              COALESCE(SUM(amount) FILTER (WHERE status='ESTIMATED'),0) AS estimated
            FROM aic_income_records WHERE created_at >= date_trunc('day',now()) GROUP BY currency ORDER BY currency
            """);
        var expenses = jdbc.queryForList("""
            SELECT currency, COALESCE(SUM(amount),0) AS total
            FROM aic_expense_records WHERE expense_date >= date_trunc('day',now()) GROUP BY currency ORDER BY currency
            """);
        String body = """
            AIC Daily Operations Report

            Opportunities discovered today: %d
            Active projects: %d
            Pending agent tasks: %d
            Failed tasks today: %d
            Pending owner approvals: %d

            Income by currency (received / pending / estimated):
            %s

            Expenses by currency:
            %s

            Note: currencies are not combined. Estimated and pending amounts are not realized profit.
            Execution remains controlled by owner approvals and demo/production policy.
            """.formatted(
                discovered == null ? 0 : discovered,
                activeProjects == null ? 0 : activeProjects,
                pendingTasks == null ? 0 : pendingTasks,
                failedTasks == null ? 0 : failedTasks,
                pendingApprovals == null ? 0 : pendingApprovals,
                incomes,
                expenses
            );
        notifications.notifyOwner("AIC Daily Income & Operations Report", body);
    }
}
