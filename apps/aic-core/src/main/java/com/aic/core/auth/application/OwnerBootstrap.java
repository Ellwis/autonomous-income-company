package com.aic.core.auth.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * First owner creation is performed once through the public, one-time setup API.
 * Passwords in environment variables must never bypass TOTP provisioning.
 */
@Component
public class OwnerBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(OwnerBootstrap.class);

    @Override
    public void run(ApplicationArguments args) {
        log.info("Owner account provisioning is available through the one-time setup screen; environment-based account creation is disabled.");
    }
}
