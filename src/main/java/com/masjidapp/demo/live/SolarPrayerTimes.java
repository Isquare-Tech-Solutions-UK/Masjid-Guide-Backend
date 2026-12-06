package com.masjidapp.demo.live;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Approximate prayer times for the demo masjid's sample timetable (NOAA solar
 * position; Fajr at 18°, Isha at 17°, Asr at one shadow length). Good enough for
 * a demo, never used for a real masjid. Where the sun never gets low enough
 * (UK summer nights), Fajr and Isha fall back to 90 minutes from sunrise and sunset.
 */
final class SolarPrayerTimes {

    record Day(LocalTime fajr, LocalTime sunrise, LocalTime zuhr, LocalTime asr, LocalTime maghrib, LocalTime isha) {
    }

    private SolarPrayerTimes() {
    }

    static Day of(LocalDate date, double latitude, double longitude, ZoneId zone) {
        double n = date.getDayOfYear();
        double gamma = 2 * Math.PI / 365 * (n - 1);
        double eqTime = 229.18 * (0.000075 + 0.001868 * Math.cos(gamma) - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2 * gamma) - 0.040849 * Math.sin(2 * gamma));
        double decl = 0.006918 - 0.399912 * Math.cos(gamma) + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2 * gamma) + 0.000907 * Math.sin(2 * gamma)
                - 0.002697 * Math.cos(3 * gamma) + 0.00148 * Math.sin(3 * gamma);
        double lat = Math.toRadians(latitude);
        double noonUtcMinutes = 720 - 4 * longitude - eqTime;

        Double sunriseOffset = hourAngleMinutes(-0.833, lat, decl);
        double sunrise = noonUtcMinutes - sunriseOffset;
        double sunset = noonUtcMinutes + sunriseOffset;
        Double fajrOffset = hourAngleMinutes(-18, lat, decl);
        Double ishaOffset = hourAngleMinutes(-17, lat, decl);
        double fajr = fajrOffset == null ? sunrise - 90 : noonUtcMinutes - fajrOffset;
        double isha = ishaOffset == null ? sunset + 90 : noonUtcMinutes + ishaOffset;
        // Asr: the sun's altitude where a shadow is its object's length plus the noon shadow.
        double asrAltitude = Math.toDegrees(Math.atan(1 / (1 + Math.tan(Math.abs(lat - decl)))));
        Double asrOffset = hourAngleMinutes(asrAltitude, lat, decl);
        double asr = asrOffset == null ? noonUtcMinutes + 180 : noonUtcMinutes + asrOffset;

        return new Day(local(date, fajr, zone), local(date, sunrise, zone), local(date, noonUtcMinutes + 2, zone),
                local(date, asr, zone), local(date, sunset + 1, zone), local(date, isha, zone));
    }

    /** Minutes from solar noon to when the sun is at {@code altitude} degrees, or null if it never is. */
    private static Double hourAngleMinutes(double altitude, double lat, double decl) {
        double cos = (Math.sin(Math.toRadians(altitude)) - Math.sin(lat) * Math.sin(decl)) / (Math.cos(lat) * Math.cos(decl));
        if (cos < -1 || cos > 1) return null;
        return Math.toDegrees(Math.acos(cos)) * 4;
    }

    private static LocalTime local(LocalDate date, double utcMinutes, ZoneId zone) {
        ZonedDateTime utc = date.atStartOfDay(ZoneId.of("UTC")).plusSeconds(Math.round(utcMinutes * 60));
        return utc.withZoneSameInstant(zone).toLocalTime().withSecond(0).withNano(0);
    }
}
