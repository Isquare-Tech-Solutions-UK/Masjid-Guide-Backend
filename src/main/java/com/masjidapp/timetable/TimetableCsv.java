package com.masjidapp.timetable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a prayer timetable CSV: one row per day. Every row is checked and every
 * problem reported with its row number; the caller saves nothing unless there
 * are none.
 */
public final class TimetableCsv {

    /** Up to about three years of days in one file. */
    public static final int MAX_ROWS = 1100;

    static final String[] PRAYERS = {"fajr", "zuhr", "asr", "maghrib", "isha"};
    private static final int JUMUAH_SLOTS = 3;

    /** The columns of the template, in order. */
    public static final List<String> COLUMNS = columns();

    private static final Map<String, String> ALIASES = Map.of(
            "dhuhr", "zuhr", "duhr", "zuhr", "zohr", "zuhr", "magrib", "maghrib", "esha", "isha",
            "jamah", "jamaah", "jamat", "jamaah", "athan", "start", "adhan", "start");

    private static final Map<String, String> JUMUAH_ALIASES = Map.of(
            "jummah", "jumuah", "jumma", "jumuah", "juma", "jumuah", "jumah", "jumuah", "jumaa", "jumuah",
            "khutba", "khutbah");

    private static final DateTimeFormatter UK_DATE = DateTimeFormatter.ofPattern("d/M/uuuu");
    private static final Pattern TIME_24 = Pattern.compile("(\\d{1,2})[:.](\\d{2})");
    private static final Pattern TIME_12 = Pattern.compile("(\\d{1,2})[:.](\\d{2})\\s*([ap])\\.?m\\.?",
            Pattern.CASE_INSENSITIVE);

    private TimetableCsv() {
    }

    /** One day, ready to save: prayers and jumuah in the stored JSON shape. */
    public record Day(LocalDate date, String hijriDate, JsonNode prayers, JsonNode jumuahTimes) {
    }

    public record Problem(int row, String message) {
    }

    public record Result(List<Day> days, List<Problem> problems) {
        public boolean ok() {
            return problems.isEmpty() && !days.isEmpty();
        }
    }

    public static String template() {
        String header = String.join(",", COLUMNS);
        String example = "2026-12-04,06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,23 Jumada al-Akhirah 1448,"
                + "12:30,13:00,13:30,14:00,,";
        return header + "\r\n" + example + "\r\n";
    }

    public static Result read(byte[] bytes) {
        List<Problem> problems = new ArrayList<>();
        List<Day> days = new ArrayList<>();
        List<List<String>> rows = parse(new String(bytes, StandardCharsets.UTF_8));
        rows.removeIf(TimetableCsv::blank);
        if (rows.isEmpty()) {
            problems.add(new Problem(1, "The file is empty. Start from the template."));
            return new Result(days, problems);
        }

        Map<String, Integer> index = headerIndex(rows.get(0));
        List<String> missing = new ArrayList<>();
        for (String column : COLUMNS) {
            if (required(column) && !index.containsKey(column)) {
                missing.add(column);
            }
        }
        if (!missing.isEmpty()) {
            problems.add(new Problem(1, "Missing columns: " + String.join(", ", missing)
                    + ". The first row must be the column names from the template."));
            return new Result(days, problems);
        }
        if (rows.size() - 1 > MAX_ROWS) {
            problems.add(new Problem(1, "Too many rows: at most " + MAX_ROWS + " days per file."));
            return new Result(days, problems);
        }

        Map<LocalDate, Integer> seen = new HashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            int rowNumber = i + 1;
            Day day = readRow(rows.get(i), index, rowNumber, problems);
            if (day == null) {
                continue;
            }
            Integer first = seen.putIfAbsent(day.date(), rowNumber);
            if (first != null) {
                problems.add(new Problem(rowNumber, day.date() + " is already on row " + first));
                continue;
            }
            days.add(day);
        }
        return new Result(days, problems);
    }

    private static Day readRow(List<String> row, Map<String, Integer> index, int rowNumber, List<Problem> problems) {
        int before = problems.size();
        String rawDate = cell(row, index, "date");
        LocalDate date = parseDate(rawDate);
        if (date == null) {
            problems.add(new Problem(rowNumber, rawDate.isEmpty() ? "Date is missing"
                    : "Date \"" + rawDate + "\" is not a date (use 2026-12-05 or 05/12/2026)"));
        }

        ObjectNode prayers = JsonNodeFactory.instance.objectNode();
        for (String prayer : PRAYERS) {
            LocalTime start = time(row, index, prayer + "_start", label(prayer) + " start", true, rowNumber, problems);
            LocalTime jamaah = time(row, index, prayer + "_jamaah", label(prayer) + " Jama'ah", true, rowNumber, problems);
            if (start != null && jamaah != null && jamaah.isBefore(start)) {
                problems.add(new Problem(rowNumber, label(prayer) + " Jama'ah " + format(jamaah)
                        + " is before start " + format(start)
                        + (jamaah.getHour() < 12 ? " (write afternoon times as 13:15 or 1:15 pm)" : "")));
            }
            ObjectNode times = prayers.putObject(prayer);
            if (start != null) times.put("athan", format(start));
            if (jamaah != null) times.put("jamah", format(jamaah));
        }
        LocalTime sunrise = time(row, index, "sunrise", "Sunrise", false, rowNumber, problems);
        if (sunrise != null) {
            prayers.putObject("sunrise").put("athan", format(sunrise));
        }
        // Keep the stored order: fajr, sunrise, zuhr, asr, maghrib, isha.
        ObjectNode ordered = JsonNodeFactory.instance.objectNode();
        ordered.set("fajr", prayers.get("fajr"));
        if (prayers.has("sunrise")) ordered.set("sunrise", prayers.get("sunrise"));
        for (int p = 1; p < PRAYERS.length; p++) ordered.set(PRAYERS[p], prayers.get(PRAYERS[p]));

        ArrayNode jumuah = JsonNodeFactory.instance.arrayNode();
        for (int slot = 1; slot <= JUMUAH_SLOTS; slot++) {
            String name = "Jumu'ah " + slot;
            LocalTime khutbah = time(row, index, "jumuah_" + slot + "_khutbah", name + " khutbah", false, rowNumber, problems);
            LocalTime jamaah = time(row, index, "jumuah_" + slot + "_jamaah", name + " Jama'ah", false, rowNumber, problems);
            if (khutbah == null && jamaah == null) {
                continue;
            }
            if (jamaah == null) {
                problems.add(new Problem(rowNumber, name + " has a khutbah time but no Jama'ah time"));
                continue;
            }
            if (khutbah != null && jamaah.isBefore(khutbah)) {
                problems.add(new Problem(rowNumber, name + " Jama'ah " + format(jamaah)
                        + " is before its khutbah " + format(khutbah)));
            }
            ObjectNode entry = jumuah.addObject();
            if (khutbah != null) entry.put("khutbah", format(khutbah));
            entry.put("jamah", format(jamaah));
        }

        String hijri = cell(row, index, "hijri_date");
        if (hijri.length() > 50) {
            problems.add(new Problem(rowNumber, "Hijri date is longer than 50 characters"));
        }
        if (problems.size() > before) {
            return null;
        }
        // Many timetables repeat the Jumu'ah columns on every row; only Fridays keep them.
        boolean friday = date.getDayOfWeek() == java.time.DayOfWeek.FRIDAY;
        return new Day(date, hijri.isEmpty() ? null : hijri, ordered, jumuah.isEmpty() || !friday ? null : jumuah);
    }

    private static LocalTime time(List<String> row, Map<String, Integer> index, String column, String label,
                                  boolean required, int rowNumber, List<Problem> problems) {
        String raw = cell(row, index, column);
        if (raw.isEmpty()) {
            if (required) {
                problems.add(new Problem(rowNumber, label + " is missing"));
            }
            return null;
        }
        LocalTime parsed = parseTime(raw);
        if (parsed == null) {
            problems.add(new Problem(rowNumber, label + " \"" + raw + "\" is not a time (use 13:15 or 1:15 pm)"));
        }
        return parsed;
    }

    static LocalDate parseDate(String raw) {
        if (raw.isEmpty()) return null;
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException ignored) {
            // try the UK form
        }
        try {
            return LocalDate.parse(raw, UK_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static LocalTime parseTime(String raw) {
        Matcher twelve = TIME_12.matcher(raw.trim());
        if (twelve.matches()) {
            int hour = Integer.parseInt(twelve.group(1));
            int minute = Integer.parseInt(twelve.group(2));
            if (hour < 1 || hour > 12 || minute > 59) return null;
            boolean pm = twelve.group(3).equalsIgnoreCase("p");
            return LocalTime.of(hour % 12 + (pm ? 12 : 0), minute);
        }
        Matcher twentyFour = TIME_24.matcher(raw.trim());
        if (twentyFour.matches()) {
            int hour = Integer.parseInt(twentyFour.group(1));
            int minute = Integer.parseInt(twentyFour.group(2));
            if (hour > 23 || minute > 59) return null;
            return LocalTime.of(hour, minute);
        }
        return null;
    }

    private static String format(LocalTime time) {
        return String.format("%02d:%02d", time.getHour(), time.getMinute());
    }

    private static String label(String prayer) {
        return Character.toUpperCase(prayer.charAt(0)) + prayer.substring(1);
    }

    private static boolean required(String column) {
        return column.equals("date") || column.endsWith("_start") || (column.endsWith("_jamaah") && !column.startsWith("jumuah"));
    }

    private static List<String> columns() {
        List<String> columns = new ArrayList<>();
        columns.add("date");
        columns.add("fajr_start");
        columns.add("fajr_jamaah");
        columns.add("sunrise");
        for (int p = 1; p < PRAYERS.length; p++) {
            columns.add(PRAYERS[p] + "_start");
            columns.add(PRAYERS[p] + "_jamaah");
        }
        columns.add("hijri_date");
        for (int slot = 1; slot <= JUMUAH_SLOTS; slot++) {
            columns.add("jumuah_" + slot + "_khutbah");
            columns.add("jumuah_" + slot + "_jamaah");
        }
        return List.copyOf(columns);
    }

    /** Column name to position. Names are matched loosely: case, spaces and common spellings. */
    private static Map<String, Integer> headerIndex(List<String> header) {
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            index.putIfAbsent(normalise(header.get(i)), i);
        }
        return index;
    }

    static String normalise(String name) {
        String key = name.trim().toLowerCase(Locale.ROOT).replace("'", "").replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_|_$", "");
        StringBuilder out = new StringBuilder();
        for (String part : key.split("_")) {
            if (!out.isEmpty()) out.append('_');
            out.append(ALIASES.getOrDefault(part, JUMUAH_ALIASES.getOrDefault(part, part)));
        }
        return out.toString();
    }

    private static String cell(List<String> row, Map<String, Integer> index, String column) {
        Integer i = index.get(column);
        return i == null || i >= row.size() ? "" : row.get(i).trim();
    }

    private static boolean blank(List<String> row) {
        return row.stream().allMatch(String::isBlank);
    }

    /** Comma, or semicolon when the header row uses it (Excel in many European locales). */
    private static char delimiter(String text) {
        int end = text.indexOf('\n');
        String header = end < 0 ? text : text.substring(0, end);
        long commas = header.chars().filter(c -> c == ',').count();
        long semicolons = header.chars().filter(c -> c == ';').count();
        return semicolons > commas ? ';' : ',';
    }

    /** RFC 4180 CSV: quoted fields, doubled quotes, CRLF or LF. Drops an Excel BOM. */
    static List<List<String>> parse(String text) {
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        char delimiter = delimiter(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == delimiter) {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (!field.isEmpty() || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }
}
