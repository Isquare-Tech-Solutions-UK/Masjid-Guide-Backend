package com.masjidapp.timetable;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class TimetableCsvTest {

    private static TimetableCsv.Result read(String csv) {
        return TimetableCsv.read(csv.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void theTemplateReadsWithoutProblems() {
        TimetableCsv.Result result = read(TimetableCsv.template());
        assertThat(result.problems()).isEmpty();
        assertThat(result.ok()).isTrue();
        TimetableCsv.Day day = result.days().get(0);
        assertThat(day.date()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(day.prayers().toString()).isEqualTo(
                "{\"fajr\":{\"athan\":\"06:10\",\"jamah\":\"06:40\"},\"sunrise\":{\"athan\":\"07:45\"},"
                        + "\"zuhr\":{\"athan\":\"12:05\",\"jamah\":\"12:45\"},\"asr\":{\"athan\":\"13:50\",\"jamah\":\"14:15\"},"
                        + "\"maghrib\":{\"athan\":\"15:50\",\"jamah\":\"15:55\"},\"isha\":{\"athan\":\"17:30\",\"jamah\":\"19:00\"}}");
        assertThat(day.jumuahTimes().toString()).isEqualTo(
                "[{\"khutbah\":\"12:30\",\"jamah\":\"13:00\"},{\"khutbah\":\"13:30\",\"jamah\":\"14:00\"}]");
        assertThat(day.hijriDate()).isEqualTo("23 Jumada al-Akhirah 1448");
    }

    @Test
    void acceptsLooseHeadersUkDatesTwelveHourTimesSemicolonsAndABom() {
        String csv = "﻿Date;Fajr Athan;Fajr Jamah;Dhuhr Start;Dhuhr Jamat;Asr Start;Asr Jamaah;"
                + "Maghrib Start;Maghrib Jamaah;Isha Start;Isha Jamaah;Jummah 1 Khutba;Jummah 1 Jamaah\r\n"
                + "04/12/2026;6:11 am;6.40;12:06;1:00 pm;1:50 pm;2:15 PM;15:51;15:56;17:31;19:00;;13:00\r\n";
        TimetableCsv.Result result = read(csv);
        assertThat(result.problems()).isEmpty();
        TimetableCsv.Day day = result.days().get(0);
        assertThat(day.date()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(day.prayers().at("/fajr/athan").asText()).isEqualTo("06:11");
        assertThat(day.prayers().at("/fajr/jamah").asText()).isEqualTo("06:40");
        assertThat(day.prayers().at("/zuhr/jamah").asText()).isEqualTo("13:00");
        assertThat(day.prayers().has("sunrise")).isFalse();
        assertThat(day.jumuahTimes().toString()).isEqualTo("[{\"jamah\":\"13:00\"}]");
        assertThat(day.hijriDate()).isNull();
    }

    @Test
    void reportsEveryProblemWithItsRow() {
        String header = String.join(",", TimetableCsv.COLUMNS) + "\n";
        String csv = header
                + "2026-12-01,06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n"
                + "not a day,06:10,06:40,,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n"
                + "2026-12-03,06:10,,,12:05,1:15,13:50,14:15,15:50,15:55,17:30,25:00,,13:00,,,,,\n"
                + "2026-12-01,06:10,06:40,,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n";
        TimetableCsv.Result result = read(csv);
        assertThat(result.ok()).isFalse();
        assertThat(result.problems()).extracting(TimetableCsv.Problem::row, TimetableCsv.Problem::message)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(3, "Date \"not a day\" is not a date (use 2026-12-05 or 05/12/2026)"),
                        org.assertj.core.groups.Tuple.tuple(4, "Fajr Jama'ah is missing"),
                        org.assertj.core.groups.Tuple.tuple(4, "Zuhr Jama'ah 01:15 is before start 12:05 (write afternoon times as 13:15 or 1:15 pm)"),
                        org.assertj.core.groups.Tuple.tuple(4, "Isha Jama'ah \"25:00\" is not a time (use 13:15 or 1:15 pm)"),
                        org.assertj.core.groups.Tuple.tuple(4, "Jumu'ah 1 has a khutbah time but no Jama'ah time"),
                        org.assertj.core.groups.Tuple.tuple(5, "2026-12-01 is already on row 2"));
        assertThat(result.days()).hasSize(1);
    }

    @Test
    void missingColumnsAndEmptyFilesAreReportedOnTheHeaderRow() {
        assertThat(read("").problems()).extracting(TimetableCsv.Problem::message)
                .containsExactly("The file is empty. Start from the template.");
        assertThat(read("date,fajr_start\n2026-12-01,06:10\n").problems().get(0).message())
                .startsWith("Missing columns: fajr_jamaah, zuhr_start");
    }

    @Test
    void quotedFieldsKeepTheirCommas() {
        String csv = String.join(",", TimetableCsv.COLUMNS) + "\n"
                + "2026-12-01,06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,\"1 Jumada, 1448\",,,,,,\n";
        assertThat(read(csv).days().get(0).hijriDate()).isEqualTo("1 Jumada, 1448");
    }

    @Test
    void parsesTimes() {
        assertThat(TimetableCsv.parseTime("12:00 am")).isEqualTo(LocalTime.MIDNIGHT);
        assertThat(TimetableCsv.parseTime("12:30 p.m.")).isEqualTo(LocalTime.of(12, 30));
        assertThat(TimetableCsv.parseTime("13:00 pm")).isNull();
        assertThat(TimetableCsv.parseTime("7")).isNull();
    }
}
