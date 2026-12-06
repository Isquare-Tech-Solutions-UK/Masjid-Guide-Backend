package com.masjidapp.tenant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration
public class SchedulingConfig {

    /** Timed jobs run unless app.scheduler.enabled=false (tests call jobs directly). */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "app.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
    static class Enabled {
    }

    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Migrations write to every masjid's rows (seeds, backfills), so they run
     * as root: the connection gets app.rls_bypass=on.
     */
    @Bean
    public FlywayMigrationStrategy rootFlywayMigrationStrategy() {
        return flyway -> TenantContext.runAsRoot(() -> {
            flyway.migrate();
        });
    }
}
