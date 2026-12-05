package com.masjidapp.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalTime;
import java.time.ZoneId;

/**
 * When demo calls can be booked (app.demo.*): weekdays between {@code firstCall}
 * and {@code lastCall}, every {@code minutes}, from {@code noticeHours} ahead up
 * to {@code daysAhead} days, in {@code zone}. Each booking is emailed to
 * {@code notifyEmail}; without one it is only logged.
 */
@ConfigurationProperties(prefix = "app.demo")
public record DemoProperties(String notifyEmail, String zone, LocalTime firstCall, LocalTime lastCall,
                             Integer minutes, Integer noticeHours, Integer daysAhead) {

    public DemoProperties {
        if (zone == null || zone.isBlank()) zone = "Europe/London";
        if (firstCall == null) firstCall = LocalTime.of(10, 0);
        if (lastCall == null) lastCall = LocalTime.of(17, 0);
        if (minutes == null || minutes <= 0) minutes = 30;
        if (noticeHours == null || noticeHours < 0) noticeHours = 12;
        if (daysAhead == null || daysAhead <= 0) daysAhead = 14;
    }

    public ZoneId zoneId() {
        return ZoneId.of(zone);
    }
}
