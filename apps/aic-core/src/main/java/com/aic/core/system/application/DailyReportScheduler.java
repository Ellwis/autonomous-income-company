package com.aic.core.system.application;

import com.aic.core.autonomy.AutonomyReport;
import com.aic.core.notifications.application.NotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DailyReportScheduler {
    private final AutonomyReport reports;
    private final NotificationService notifications;
    private final ObjectMapper mapper;
    public DailyReportScheduler(AutonomyReport reports,NotificationService notifications,ObjectMapper mapper){
        this.reports=reports;this.notifications=notifications;this.mapper=mapper;
    }
    @Scheduled(cron="${aic.daily-report-cron:0 0 9 * * *}",zone="${aic.timezone:UTC}")
    public void sendDailyReport(){
        var report=reports.report();
        String body;
        try {body="گزارش روزانه AIC — فقط دریافتی تأییدشده و هزینه‌های ثبت‌شده\n\n"+mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report);}
        catch(Exception e){throw new IllegalStateException("Unable to serialize daily autonomy report",e);}
        notifications.notifyOwner("AIC — گزارش روزانه درآمد و فعالیت",body);
    }
}
