package com.aic.core.notifications.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private final JdbcTemplate jdbc;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String ownerEmail;
    private final String fromEmail;
    private final boolean enabled;
    private final boolean configured;

    public NotificationService(JdbcTemplate jdbc, ObjectProvider<JavaMailSender> mailSender,
            @Value("${aic.owner-notification-email:}") String ownerEmail,
            @Value("${aic.email-from:}") String fromEmail,
            @Value("${aic.email-enabled:false}") boolean enabled,
            @Value("${spring.mail.host:}") String smtpHost) {
        this.jdbc = jdbc; this.mailSender = mailSender;
        this.ownerEmail = ownerEmail == null ? "" : ownerEmail.trim();
        this.fromEmail = fromEmail == null ? "" : fromEmail.trim();
        this.enabled = enabled;
        this.configured = smtpHost != null && !smtpHost.isBlank() && !this.ownerEmail.isBlank() && !this.fromEmail.isBlank();
    }

    public UUID notifyOwner(String subject, String body) {
        if (ownerEmail.isBlank()) {
            log.info("Owner email notification not queued: OWNER_NOTIFICATION_EMAIL is not configured. Subject={}", subject);
            return null;
        }
        UUID id = UUID.randomUUID();
        String status = enabled && configured ? "PENDING" : "WAITING_CONFIG";
        jdbc.update("INSERT INTO aic_email_outbox(id,recipient,subject,body,status) VALUES (?,?,?,?,?)",
            id, ownerEmail, subject, body, status);
        return id;
    }

    @Scheduled(fixedDelayString = "${aic.email-poll-interval-ms:15000}")
    public void deliverPendingEmails() {
        if (!enabled || !configured) return;
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) return;
        List<Map<String,Object>> messages = jdbc.queryForList("""
            SELECT id, recipient, subject, body FROM aic_email_outbox
            WHERE status IN ('PENDING','WAITING_CONFIG') AND attempt_count < 3
            ORDER BY created_at ASC LIMIT 10
            """);
        for (Map<String,Object> message : messages) {
            UUID id = (UUID) message.get("id");
            if (jdbc.update("UPDATE aic_email_outbox SET status='SENDING' WHERE id=? AND status IN ('PENDING','WAITING_CONFIG')", id) != 1) continue;
            try {
                SimpleMailMessage mail = new SimpleMailMessage();
                mail.setFrom(fromEmail);
                mail.setTo(String.valueOf(message.get("recipient")));
                mail.setSubject(String.valueOf(message.get("subject")));
                mail.setText(String.valueOf(message.get("body")));
                sender.send(mail);
                jdbc.update("UPDATE aic_email_outbox SET status='SENT', sent_at=now(), attempt_count=attempt_count+1 WHERE id=?", id);
            } catch (Exception ex) {
                jdbc.update("""
                    UPDATE aic_email_outbox
                    SET status=CASE WHEN attempt_count + 1 >= 3 THEN 'DEAD' ELSE 'PENDING' END,
                        attempt_count=attempt_count+1, last_error=?
                    WHERE id=?
                    """, safe(ex), id);
                log.error("Email delivery failed for notification {}", id);
            }
        }
    }

    private String safe(Exception ex) {
        String text = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        return text.length() > 900 ? text.substring(0, 900) : text;
    }
}
