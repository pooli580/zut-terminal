package org.zutcampus.app;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PortalSchedule {
    record Row(String title, String room, String date, String weekday, String time, String period, String weeks) {}
    record Result(List<Lesson> lessons, int skipped, boolean needsAnchor, boolean needsCampus,
                  boolean needsWeekDate, int missingDates, int missingTimes) {}

    enum Campus {
        LONGHU("龙湖校区", "08:30", "10:10", "10:30", "12:10", "14:00", "15:40", "16:00", "17:40", "18:00", "19:40"),
        ZHONGYUAN("中原校区", "08:00", "09:40", "10:00", "11:40", "14:30", "16:10", "16:20", "18:00", "19:00", "20:30");

        final String label;
        final String[] times;

        Campus(String label, String... times) {
            this.label = label;
            this.times = times;
        }
    }

    private static final String DATE_TEXT = "(?:20[0-9]{2}\\s*[-/.年]\\s*)?[0-9]{1,2}\\s*[-/.月]\\s*[0-9]{1,2}日?";
    private static final Pattern DATE = Pattern.compile("(?<![0-9:：])(?:(20[0-9]{2})\\s*[-/.年]\\s*)?([0-9]{1,2})\\s*[-/.月]\\s*([0-9]{1,2})(?![0-9:：])");
    private static final Pattern WEEK_DATES = Pattern.compile("(?<![0-9])(" + DATE_TEXT + ")\\s*(?:到|至|[-—–~～]+)\\s*(" + DATE_TEXT + ")(?![0-9])");
    private static final Pattern WEEK_START = Pattern.compile("本周开始\\s*[:：]\\s*(" + DATE_TEXT + ")");
    private static final Pattern TIME = Pattern.compile("([0-9]{1,2})[:：]([0-9]{2})\\s*[-－—–~～至]+\\s*([0-9]{1,2})[:：]([0-9]{2})");
    private static final Pattern WEEK = Pattern.compile("(?:第\\s*)?([0-9]{1,2})\\s*(?:[-－—–~～至]\\s*([0-9]{1,2}))?\\s*(?:周)?\\s*([单双])?(?:周)?");
    private static final String WEEK_NUMBER = "([0-9]{1,2}|[一二三四五六七八九十]{1,3})";
    private static final Pattern SHOWN_WEEK = Pattern.compile("(?:第\\s*" + WEEK_NUMBER
            + "\\s*周|(?:当前周|教学周|周次)\\s*[:：]?\\s*" + WEEK_NUMBER + "(?![0-9]|\\s*[-—–~至]\\s*[0-9])|(?<![0-9—–-])"
            + WEEK_NUMBER + "\\s*周(?=\\s|$))");
    private static final Pattern PERIOD = Pattern.compile("第?\\s*([一二三四五1-5])\\s*大节");
    private static final Pattern SECTION_BLOCK = Pattern.compile("第?\\s*(\\d{1,2})\\s*[-—–~～至]\\s*(\\d{1,2})\\s*节?");
    private static final Pattern DAY = Pattern.compile("(?:星期|周|礼拜)\\s*([一二三四五六日天1-7])");
    private static final Pattern FIRST_MONDAY = Pattern.compile("(?:首周|第一周|第1周)[^0-9]{0,14}(20[0-9]{2}[-/.年][0-9]{1,2}[-/.月][0-9]{1,2})");
    private static final Pattern SEMESTER = Pattern.compile("(20[0-9]{2})\\s*[-–—]\\s*(20[0-9]{2})\\s*(?:学年)?\\s*(秋季|春季|第一|第二|第1|第2)学期");
    private static final int MAX_OCCURRENCES = 1200;

    static LocalDate schoolTermAnchor(String scope) {
        scope = normalize(scope);
        Matcher exact = FIRST_MONDAY.matcher(scope);
        if (exact.find()) {
            LocalDate date = date(exact.group(1), 2026);
            if (date != null && date.getDayOfWeek().getValue() == 1) return date;
        }
        if (scope.matches(".*(?:2026\\s*年?秋季|2026\\s*[-–—]\\s*2027\\s*(?:学年)?\\s*(?:秋季学期|第一学期|第1学期|[-－]1(?![0-9]))).*")) {
            return LocalDate.of(2026, 9, 7);
        }
        if (scope.matches(".*(?:2027\\s*年?春季|2026\\s*[-–—]\\s*2027\\s*(?:学年)?\\s*(?:春季学期|第二学期|第2学期|[-－]2(?![0-9]))).*")) {
            return LocalDate.of(2027, 2, 22);
        }
        return null;
    }

    static String semesterKey(String scope) {
        LocalDate official = schoolTermAnchor(scope);
        if (official != null) return official.toString();
        Matcher term = SEMESTER.matcher(normalize(scope));
        if (!term.find()) return "";
        String season = term.group(3);
        return term.group(1) + "-" + term.group(2) + "-"
                + (season.equals("秋季") || season.equals("第一") || season.equals("第1") ? "1" : "2");
    }

    static Result build(List<Row> rows, String scope, LocalDate anchor, Campus campus, LocalDate fallbackDate) {
        return build(rows, scope, anchor, campus, fallbackDate, null);
    }

    static Result build(List<Row> rows, String scope, LocalDate anchor, Campus campus, LocalDate fallbackDate,
                        LocalDate confirmedMonday) {
        scope = normalize(scope);
        Set<Lesson> lessons = new LinkedHashSet<>();
        boolean needsAnchor = false;
        boolean needsCampus = false;
        boolean needsWeekDate = false;
        int skipped = 0;
        int missingDates = 0;
        int missingTimes = 0;
        Integer currentWeek = visibleWeek(scope);
        LocalDate viewMonday = confirmedMonday != null ? confirmedMonday
                : displayedMonday(scope, anchor == null ? fallbackDate : anchor);
        Campus selectedCampus = campus;
        if (selectedCampus == null && scope.contains(Campus.LONGHU.label) != scope.contains(Campus.ZHONGYUAN.label)) {
            selectedCampus = scope.contains(Campus.LONGHU.label) ? Campus.LONGHU : Campus.ZHONGYUAN;
        }
        for (Row row : rows) {
            try {
                List<LocalDate> days = new ArrayList<>();
                LocalDate basis = viewMonday != null ? viewMonday : anchor == null ? fallbackDate : anchor;
                LocalDate explicit = nearbyDate(row.date(), basis);
                if (explicit != null) {
                    days.add(explicit);
                } else {
                    int weekday = weekday(row.weekday());
                    if (weekday == 0) weekday = weekday(row.date());
                    Set<Integer> weeks = parseWeeks(row.weeks());
                    if (weekday == 0) {
                        missingDates++;
                        skipped++;
                        continue;
                    }
                    if (viewMonday != null) {
                        days.add(viewMonday.plusDays(weekday - 1L));
                    } else {
                        if (currentWeek != null && !weeks.isEmpty() && !weeks.contains(currentWeek)) continue;
                        if (currentWeek == null && weeks.isEmpty()) {
                            needsWeekDate = true; skipped++; missingDates++; continue;
                        }
                        if (anchor == null) { needsAnchor = true; skipped++; missingDates++; continue; }
                        if (currentWeek != null) {
                            weeks.clear();
                            weeks.add(currentWeek);
                        }
                        for (int week : weeks) days.add(anchor.plusWeeks(week - 1L).plusDays(weekday - 1L));
                    }
                }
                LocalTime[] times = timeRange(row.time());
                if (times == null) {
                    int[] blocks = periodBlocks(row.period());
                    if (blocks == null) blocks = periodBlocks(row.time());
                    if (blocks == null) { skipped++; missingTimes++; continue; }
                    if (selectedCampus == null) { needsCampus = true; skipped++; continue; }
                    times = new LocalTime[] {LocalTime.parse(selectedCampus.times[blocks[0]]),
                            LocalTime.parse(selectedCampus.times[blocks[1]])};
                }
                if (row.title().isEmpty() || !times[1].isAfter(times[0])) { skipped++; missingTimes++; continue; }
                for (LocalDate day : days) {
                    lessons.add(new Lesson(row.title(), row.room(), day.atTime(times[0]), day.atTime(times[1]),
                            Lesson.Source.PORTAL));
                }
                if (lessons.size() > MAX_OCCURRENCES) return new Result(new ArrayList<>(), rows.size(), false, false, false, 0, 0);
            } catch (DateTimeException malformed) {
                skipped++;
                missingTimes++;
            }
        }
        List<Lesson> ordered = new ArrayList<>(lessons);
        ordered.sort(Comparator.comparing(Lesson::starts).thenComparing(Lesson::title));
        return new Result(ordered, skipped, needsAnchor, needsCampus, needsWeekDate, missingDates, missingTimes);
    }

    static List<Lesson> merge(List<Lesson> previous, Result incoming) {
        if (incoming.lessons().isEmpty()) return new ArrayList<>(previous);
        Set<LocalDate> refreshed = new HashSet<>();
        for (Lesson lesson : incoming.lessons()) refreshed.add(lesson.starts().toLocalDate());
        List<Lesson> merged = new ArrayList<>(previous);
        if (incoming.skipped() == 0) {
            merged.removeIf(lesson -> lesson.source() == Lesson.Source.PORTAL && refreshed.contains(lesson.starts().toLocalDate()));
        }
        for (Lesson lesson : incoming.lessons()) {
            boolean duplicate = merged.stream().anyMatch(existing -> existing.title().equals(lesson.title())
                    && existing.room().equals(lesson.room()) && existing.starts().equals(lesson.starts())
                    && existing.ends().equals(lesson.ends()));
            if (!duplicate) merged.add(lesson);
        }
        merged.sort(Comparator.comparing(Lesson::starts).thenComparing(Lesson::title));
        return merged;
    }

    static Set<Integer> parseWeeks(String input) {
        Set<Integer> weeks = new TreeSet<>();
        if (input.isEmpty()) return weeks;
        String normalized = normalize(input).replaceAll("[()]", "").replaceFirst("^(?:上课)?周次[:：]?\\s*", "");
        for (String part : normalized.split("[,，、;；]")) {
            Matcher matcher = WEEK.matcher(part.trim());
            if (!matcher.matches()) { weeks.clear(); return weeks; }
            int start = Integer.parseInt(matcher.group(1));
            int end = matcher.group(2) == null ? start : Integer.parseInt(matcher.group(2));
            if (start < 1 || end > 30 || end < start) { weeks.clear(); return weeks; }
            String parity = matcher.group(3);
            for (int week = start; week <= end; week++) {
                if (parity == null || (week % 2 == 1) == parity.equals("单")) weeks.add(week);
            }
        }
        return weeks;
    }

    private static Integer visibleWeek(String scope) {
        Matcher found = SHOWN_WEEK.matcher(FIRST_MONDAY.matcher(scope).replaceAll(""));
        Integer week = null;
        while (found.find()) {
            String number = found.group(1) != null ? found.group(1) : found.group(2) != null ? found.group(2) : found.group(3);
            int value = weekNumber(number);
            if (value < 1 || value > 30 || (week != null && week != value)) return null;
            week = value;
        }
        return week;
    }

    private static int weekNumber(String number) {
        if (number.matches("[0-9]+")) return Integer.parseInt(number);
        int tens = number.indexOf('十');
        String digits = "〇一二三四五六七八九";
        if (tens < 0) return number.length() == 1 ? digits.indexOf(number.charAt(0)) : 0;
        return (tens == 0 ? 1 : digits.indexOf(number.charAt(0))) * 10
                + (tens == number.length() - 1 ? 0 : digits.indexOf(number.charAt(tens + 1)));
    }

    private static int weekday(String input) {
        input = normalize(input);
        Matcher matcher = DAY.matcher(input);
        if (matcher.find()) return dayNumber(matcher.group(1));
        if (input.matches("[一二三四五六日天1-7]")) return dayNumber(input);
        String day = input.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
        String[] names = {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"};
        for (int index = 0; index < names.length; index++) {
            if (day.equals(names[index]) || day.equals(names[index].substring(0, 3))) return index + 1;
        }
        return 0;
    }

    private static LocalDate displayedMonday(String scope, LocalDate reference) {
        Matcher start = WEEK_START.matcher(scope);
        if (start.find()) {
            LocalDate monday = nearbyDate(start.group(1), reference);
            if (isMonday(monday)) return monday;
        }
        Matcher range = WEEK_DATES.matcher(scope);
        while (range.find()) {
            LocalDate monday = nearbyDate(range.group(1), reference);
            if (isMonday(monday) && monday.plusDays(6).equals(nearbyDate(range.group(2), monday))) return monday;
        }
        return null;
    }

    private static boolean isMonday(LocalDate date) {
        return date != null && date.getDayOfWeek().getValue() == 1;
    }

    private static LocalDate nearbyDate(String text, LocalDate reference) {
        String value = normalize(text);
        if (value.isEmpty()) return null;
        try {
            LocalDate day = date(value, reference.getYear());
            if (day == null || value.matches(".*20[0-9]{2}(?:\\s*[-/.年].*|[0-9]{4})")) return day;
            if (day.isBefore(reference.minusMonths(6))) return day.plusYears(1);
            if (day.isAfter(reference.plusMonths(6))) return day.minusYears(1);
            return day;
        } catch (DateTimeException invalidDate) {
            return null;
        }
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).replaceAll("\\s+", " ").trim();
    }

    private static int dayNumber(String input) {
        if (input.matches("[1-7]")) return Integer.parseInt(input);
        return "一二三四五六日".indexOf(input.replace("天", "日")) + 1;
    }

    private static int[] periodBlocks(String input) {
        input = normalize(input);
        Matcher matcher = PERIOD.matcher(input);
        if (matcher.find()) {
            int period = (dayNumber(matcher.group(1)) - 1) * 2;
            return new int[] {period, period + 1};
        }
        Matcher sections = SECTION_BLOCK.matcher(input);
        if (!sections.matches()) return null;
        int first = Integer.parseInt(sections.group(1));
        int last = Integer.parseInt(sections.group(2));
        return first >= 1 && last > first && last <= 10 && first % 2 == 1 && last % 2 == 0
                ? new int[] {first - 1, last - 1} : null;
    }

    private static LocalDate date(String input, int year) {
        if (input.matches("20[0-9]{6}")) return LocalDate.parse(input, DateTimeFormatter.BASIC_ISO_DATE);
        Matcher item = DATE.matcher(input);
        if (!item.find()) return null;
        return LocalDate.of(item.group(1) == null ? year : Integer.parseInt(item.group(1)),
                Integer.parseInt(item.group(2)), Integer.parseInt(item.group(3)));
    }

    private static LocalTime[] timeRange(String input) {
        Matcher matcher = TIME.matcher(input);
        if (!matcher.find()) return null;
        return new LocalTime[] {LocalTime.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))),
                LocalTime.of(Integer.parseInt(matcher.group(3)), Integer.parseInt(matcher.group(4)))};
    }

    private PortalSchedule() {}
}
