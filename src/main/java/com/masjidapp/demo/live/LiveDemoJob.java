package com.masjidapp.demo.live;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Resets the live demo on start-up and on the hour every app.demo.live.reset-hours (UK time). */
@Slf4j
@Component
@RequiredArgsConstructor
public class LiveDemoJob {

    private final LiveDemoService service;

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        run();
    }

    @Scheduled(cron = "0 0 * * * *", zone = "Europe/London")
    public void hourly() {
        if (service.enabled() && service.isResetHour()) run();
    }

    private void run() {
        if (!service.enabled()) return;
        try {
            service.reset();
        } catch (RuntimeException e) {
            log.error("Live demo reset failed", e);
        }
    }
}
