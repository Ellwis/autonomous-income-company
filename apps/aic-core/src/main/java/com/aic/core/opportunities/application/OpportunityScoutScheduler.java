package com.aic.core.opportunities.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@ConditionalOnProperty(name = {"aic.scout.enabled", "aic.scout.scheduler-enabled"}, havingValue = "true", matchIfMissing = true)
public class OpportunityScoutScheduler {
    private static final Logger log = LoggerFactory.getLogger(OpportunityScoutScheduler.class);
    private final OpportunityScoutService scout;

    public OpportunityScoutScheduler(OpportunityScoutService scout) {
        this.scout = scout;
    }

    @Scheduled(
        initialDelayString = "${aic.scout.initial-delay-ms:60000}",
        fixedDelayString = "${aic.scout.interval-ms:21600000}"
    )
    public void discoverOnSchedule() {
        try {
            scout.run("SYSTEM");
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode().value() == 409) {
                log.info("Scheduled opportunity discovery skipped because another run is active");
                return;
            }
            log.error("Scheduled opportunity discovery failed: {}", ex.getMessage());
        } catch (Exception ex) {
            log.error("Scheduled opportunity discovery failed", ex);
        }
    }
}
