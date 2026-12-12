package com.aic.core.notifications.api;

import com.aic.core.notifications.application.NotificationService;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    public NotificationController(JdbcTemplate jdbc, NotificationService notifications) {
        this.jdbc = jdbc; this.notifications = notifications;
    }

    @GetMapping
    public Map<String,Object> notifications() {
        return Map.of("data", jdbc.queryForList("SELECT id,recipient,subject,status,attempt_count,last_error,created_at,sent_at FROM aic_email_outbox ORDER BY created_at DESC LIMIT 200"));
    }

    @PostMapping("/test-email")
    public Map<String,Object> testEmail(Authentication auth) {
        var id = notifications.notifyOwner("AIC email integration test", "AIC email notification pipeline is configured. Owner: " + auth.getName());
        return Map.of("queued", id != null, "notificationId", id == null ? "" : id.toString(),
            "status", id == null ? "OWNER_EMAIL_NOT_CONFIGURED" : "QUEUED_OR_WAITING_FOR_CONFIG");
    }
}
