package org.zutcampus.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class CalendarImport {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.ROOT);
    private static final int MAX_CHARS = 2_000_000;
    private static final int MAX_LESSONS = 5_000;
    private static final List<String> DAY_NAMES = Arrays.asList("MO", "TU", "WE", "TH", "FR", "SA", "SU");
    private static final List<String> RULE_KEYS = Arrays.asList("FREQ", "COUNT", "UNTIL", "INTERVAL", "BYDAY", "WKST");

    record Result(List<Lesson> lessons, int skipped) {}

    static Result read(Reader input, LocalDate today) throws IOException {
        List<String> lines = unfold(input);
        if (lines.isEmpty() || !lines.get(0).trim().equalsIgnoreCase("BEGIN:VCALENDAR")
                || !lines.get(lines.size() - 1).trim().equalsIgnoreCase("END:VCALENDAR")) {
            throw new IOException("所选文件不是完整的 ICS 日历。");
        }
        Set<Lesson> lessons = new LinkedHashSet<>();
        List<Property> event = null;
        int skipped = 0;
        for (String line : lines) {
            if (line.equalsIgnoreCase("BEGIN:VEVENT")) {
                event = new ArrayList<>();
            } else if (line.equalsIgnoreCase("END:VEVENT") && event != null) {
                try {
                    int added = expand(event, today.minusYears(1), today.plusYears(1), lessons);
                    if (added == 0) skipped++;
                    if (lessons.size() > MAX_LESSONS) throw new IOException("课程条目过多，请导出单个学期后再导入。");
                } catch (IllegalArgumentException | java.time.DateTimeException invalidEvent) {
                    skipped++;
                }
                event = null;
            } else if (event != null) {
                Property property = Property.parse(line);
                if (property != null) event.add(property);
            }
        }
        return new Result(lessons.stream().sorted(Comparator.comparing(Lesson::starts))
                .collect(Collectors.toList()), skipped);
    }

    private static List<String> unfold(Reader input) throws IOException {
        BufferedReader reader = new BufferedReader(input);
        List<String> lines = new ArrayList<>();
        StringBuilder current = null;
        int total = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            total += line.length() + 1;
            if (total > MAX_CHARS) throw new IOException("课表文件超过大小限制。");
            if (line.isEmpty()) continue;
            if (current != null && (line.startsWith(" ") || line.startsWith("\t"))) {
                current.append(line.substring(1));
            } else {
                if (current != null) lines.add(current.toString());
                current = new StringBuilder(total == line.length() + 1 && line.startsWith("\uFEFF")
                        ? line.substring(1) : line);
            }
        }
        if (current != null) lines.add(current.toString());
        return lines;
    }

    private static int expand(List<Property> event, LocalDate earliest, LocalDate latest, Set<Lesson> lessons) {
        Property startProperty = first(event, "DTSTART");
        Property titleProperty = first(event, "SUMMARY");
        if (startProperty == null || titleProperty == null) return 0;
        Property status = first(event, "STATUS");
        if (status != null && status.value.equalsIgnoreCase("CANCELLED")) return 0;
        String title = unescape(titleProperty.value).trim();
        if (title.isEmpty()) return 0;
        Property location = first(event, "LOCATION");
        String room = location == null ? "" : unescape(location.value).trim();
        LocalDateTime start = startProperty.time(startProperty.value);
        Property end = first(event, "DTEND");
        Property length = first(event, "DURATION");
        Duration duration = end != null ? Duration.between(start, end.time(end.value))
                : length != null ? Duration.parse(length.value) : Duration.ofMinutes(50);
        if (duration.isNegative() || duration.isZero() || duration.compareTo(Duration.ofDays(1)) >= 0) return 0;
        Set<LocalDateTime> excluded = dates(event, "EXDATE");
        Set<LocalDateTime> starts = dates(event, "RDATE");
        starts.add(start);

        Property recurrence = first(event, "RRULE");
        if (recurrence != null) {
            Map<String, String> rule = new HashMap<>();
            for (String part : recurrence.value.split(";")) {
                int equals = part.indexOf('=');
                if (equals > 0) rule.put(part.substring(0, equals), part.substring(equals + 1));
            }
            String freq = rule.getOrDefault("FREQ", "");
            if (!RULE_KEYS.containsAll(rule.keySet())
                    || !(freq.equals("WEEKLY") || freq.equals("DAILY"))) return 0;
            int interval = Integer.parseInt(rule.getOrDefault("INTERVAL", "1"));
            int count = Integer.parseInt(rule.getOrDefault("COUNT", String.valueOf(Integer.MAX_VALUE)));
            if (interval < 1 || count < 1 || start.toLocalDate().isBefore(earliest.minusYears(15))) return 0;
            LocalDateTime until = rule.containsKey("UNTIL")
                    ? startProperty.time(rule.get("UNTIL")) : latest.atTime(23, 59, 59);
            EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
            if (rule.containsKey("BYDAY")) {
                for (String day : rule.get("BYDAY").split(",")) {
                    int dayIndex = DAY_NAMES.indexOf(day);
                    if (dayIndex < 0) return 0;
                    days.add(DayOfWeek.of(dayIndex + 1));
                }
            } else if (freq.equals("WEEKLY")) {
                days.add(start.getDayOfWeek());
            }
            int weekStartIndex = DAY_NAMES.indexOf(rule.getOrDefault("WKST", "MO"));
            if (weekStartIndex < 0) return 0;
            DayOfWeek weekStart = DayOfWeek.of(weekStartIndex + 1);
            LocalDate firstWeek = start.toLocalDate().with(TemporalAdjusters.previousOrSame(weekStart));
            for (LocalDate date = start.toLocalDate(); count > 0 && !date.isAfter(latest); date = date.plusDays(1)) {
                LocalDateTime occurrence = date.atTime(start.toLocalTime());
                if (occurrence.isAfter(until)) break;
                long elapsed = freq.equals("WEEKLY") ? ChronoUnit.DAYS.between(firstWeek, date) / 7
                        : ChronoUnit.DAYS.between(start.toLocalDate(), date);
                if (!date.equals(start.toLocalDate())
                        && (elapsed % interval != 0 || !days.isEmpty() && !days.contains(date.getDayOfWeek()))) continue;
                count--;
                if (!date.isBefore(earliest)) starts.add(occurrence);
            }
        }
        int included = 0;
        for (LocalDateTime time : starts) {
            LocalDate date = time.toLocalDate();
            if (date.isBefore(earliest) || date.isAfter(latest) || excluded.contains(time)) continue;
            lessons.add(new Lesson(title, room, time, time.plus(duration), Lesson.Source.ICS));
            included++;
        }
        return included;
    }

    private static Set<LocalDateTime> dates(List<Property> event, String name) {
        Set<LocalDateTime> dates = new HashSet<>();
        for (Property property : event) {
            if (property.name.equals(name)) {
                for (String value : property.value.split(",")) dates.add(property.time(value));
            }
        }
        return dates;
    }

    private static Property first(List<Property> properties, String name) {
        for (Property property : properties) {
            if (property.name.equals(name)) return property;
        }
        return null;
    }

    private static String unescape(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '\\' && i + 1 < value.length()) {
                char escaped = value.charAt(++i);
                result.append(escaped == 'n' || escaped == 'N' ? '\n' : escaped);
            } else {
                result.append(character);
            }
        }
        return result.toString();
    }

    private record Property(String name, String zone, String value) {
        static Property parse(String line) {
            int separator = line.indexOf(':');
            if (separator < 1) return null;
            String[] left = line.substring(0, separator).split(";");
            String zone = "";
            for (String param : left) {
                if (param.regionMatches(true, 0, "TZID=", 0, 5)) zone = param.substring(5).replace("\"", "");
            }
            return new Property(left[0].toUpperCase(Locale.ROOT), zone, line.substring(separator + 1));
        }

        LocalDateTime time(String raw) {
            if (raw.length() == 8) {
                return LocalDate.parse(raw, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay();
            }
            boolean utc = raw.endsWith("Z");
            String value = utc ? raw.substring(0, raw.length() - 1) : raw;
            if (value.length() == 13) value += "00";
            LocalDateTime time = LocalDateTime.parse(value, DATE_TIME);
            if (!utc && zone.isEmpty()) return time;
            try {
                ZoneId sourceZone = utc ? ZoneOffset.UTC : ZoneId.of(zone);
                return time.atZone(sourceZone).withZoneSameInstant(Lesson.CAMPUS_ZONE).toLocalDateTime();
            } catch (java.time.DateTimeException unknownZone) {
                throw new DateTimeParseException("无效的日历时区", raw, 0, unknownZone);
            }
        }
    }

    private CalendarImport() {}
}
