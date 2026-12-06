package com.masjidapp.demo.live;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class SolarPrayerTimesTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    @Test
    void winterTimesAreRoughlyRightForKent() {
        SolarPrayerTimes.Day d = SolarPrayerTimes.of(LocalDate.of(2026, 12, 21), 51.446, 0.217, LONDON);
        assertThat(d.sunrise()).isBetween(LocalTime.of(7, 55), LocalTime.of(8, 10));
        assertThat(d.zuhr()).isBetween(LocalTime.of(11, 50), LocalTime.of(12, 5));
        assertThat(d.maghrib()).isBetween(LocalTime.of(15, 45), LocalTime.of(16, 0));
        assertThat(d.fajr()).isBefore(d.sunrise());
        assertThat(d.asr()).isBetween(d.zuhr(), d.maghrib());
        assertThat(d.isha()).isAfter(d.maghrib());
    }

    @Test
    void summerNightsFallBackWhenTheSunNeverGetsLowEnough() {
        SolarPrayerTimes.Day d = SolarPrayerTimes.of(LocalDate.of(2027, 6, 21), 51.446, 0.217, LONDON);
        assertThat(d.sunrise()).isBetween(LocalTime.of(4, 35), LocalTime.of(4, 50));
        assertThat(d.maghrib()).isBetween(LocalTime.of(21, 15), LocalTime.of(21, 30));
        assertThat(d.fajr()).isEqualTo(d.sunrise().minusMinutes(90));
        assertThat(d.isha()).isAfter(d.maghrib());
    }
}
