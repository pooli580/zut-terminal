package org.zutcampus.app;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PortalScheduleTest {
    private static final LocalDate TERM = LocalDate.of(2026, 9, 7);

    @Test
    public void keepsAlternatingWeeksAndOneOffDateSeparate() {
        List<PortalSchedule.Row> rows = Arrays.asList(
                new PortalSchedule.Row("理论", "A101", "", "星期一", "08:30—10:10", "", "第1-5周（单周）"),
                new PortalSchedule.Row("实验", "A201", "", "星期一", "10:30—12:10", "", "第1-5周（双周）"),
                new PortalSchedule.Row("调课", "A302", "2026年10月8日", "", "14:00—15:40", "", ""));
        PortalSchedule.Result result = PortalSchedule.build(rows, "2026-2027学年 第一学期", TERM, null, TERM);
        assertEquals(0, result.skipped());
        assertEquals(6, result.lessons().size());
        assertEquals("理论", result.lessons().get(0).title());
        assertEquals("实验", result.lessons().get(1).title());
        assertEquals(LocalDateTime.of(2026, 9, 14, 10, 30), result.lessons().get(1).starts());
        assertEquals(LocalDateTime.of(2026, 10, 8, 14, 0), result.lessons().get(5).starts());
    }

    @Test
    public void weeklyPageUsesItsSelectedWeekOnce() {
        PortalSchedule.Row row = new PortalSchedule.Row("实验", "", "", "周三", "", "第二大节", "1-19周");
        PortalSchedule.Result result = PortalSchedule.build(Collections.singletonList(row), "第12周 龙湖校区", TERM, null, TERM);
        assertEquals(0, result.skipped());
        assertEquals(1, result.lessons().size());
        assertEquals(LocalDateTime.of(2026, 11, 25, 10, 30), result.lessons().get(0).starts());
    }

    @Test
    public void waitsForMissingAnchorAndDoesNotGuessWeek() {
        PortalSchedule.Row row = new PortalSchedule.Row("实验", "", "", "周三", "10:30–11:40", "", "");
        PortalSchedule.Result unknown = PortalSchedule.build(Collections.singletonList(row), "我的课表", null, null, TERM);
        assertTrue(unknown.lessons().isEmpty());
        PortalSchedule.Result selected = PortalSchedule.build(Collections.singletonList(row), "第12周", null, null, TERM);
        assertTrue(selected.needsAnchor());
    }

    @Test
    public void refreshingASingleWeekPreservesOtherWeeksAndLocalCourses() {
        Lesson oldWeek = lesson("旧的教务课", TERM, Lesson.Source.PORTAL);
        Lesson otherWeek = lesson("下周课", TERM.plusWeeks(1), Lesson.Source.PORTAL);
        Lesson manual = lesson("手动添加", TERM, Lesson.Source.MANUAL);
        Lesson ics = lesson("日历导入", TERM, Lesson.Source.ICS);
        Lesson newest = lesson("调课后", TERM, Lesson.Source.PORTAL);
        PortalSchedule.Result fetched = new PortalSchedule.Result(Collections.singletonList(newest), 0, false, false, false, 0, 0);
        List<Lesson> stored = PortalSchedule.merge(Arrays.asList(oldWeek, otherWeek, manual, ics), fetched);
        assertEquals(4, stored.size());
        assertTrue(stored.containsAll(Arrays.asList(newest, otherWeek, manual, ics)));
        assertFalse(stored.contains(oldWeek));
        assertEquals(stored, PortalSchedule.merge(stored, fetched));
    }

    @Test
    public void recognizesTheSchoolSemesterAndEveryWeekInTheCourseCard() {
        String semester = "课表查看 2026-2027学年秋季学期";
        LocalDate first = PortalSchedule.schoolTermAnchor(semester);
        assertEquals(TERM, first);
        PortalSchedule.Row normal = new PortalSchedule.Row("测试课程", "", "", "星期一", "", "1-2节",
                "1-5周,7-8周,10周,12-13周,15周");
        PortalSchedule.Row lab = new PortalSchedule.Row("测试实验", "", "", "星期四", "", "1-6节", "19周");
        PortalSchedule.Result result = PortalSchedule.build(Arrays.asList(normal, lab), semester, first,
                PortalSchedule.Campus.LONGHU, LocalDate.of(2026, 11, 29));
        assertEquals(12, result.lessons().size());
        assertEquals(0, result.skipped());
        assertFalse(result.lessons().stream().anyMatch(item -> item.starts().toLocalDate().equals(first.plusWeeks(5))));
        Lesson experimental = result.lessons().get(11);
        assertEquals(first.plusWeeks(18).plusDays(3).atTime(8, 30), experimental.starts());
        assertEquals(first.plusWeeks(18).plusDays(3).atTime(15, 40), experimental.ends());
    }

    @Test
    public void readsDatesAcrossNewYearAndDoesNotConfuseTimesWithDates() {
        PortalSchedule.Row dated = new PortalSchedule.Row("节后课程", "", "１ 月\n１ 日", "", "08:30-10:10", "", "");
        PortalSchedule.Row weekday = new PortalSchedule.Row("周六课程", "", "10:11-12:13", "周六", "11:00-12:00", "", "");
        LocalDate expected = LocalDate.of(2027, 1, 1);
        PortalSchedule.Result result = PortalSchedule.build(Arrays.asList(dated, weekday),
                "12月28日 至 1月3日", TERM, null, expected);
        assertEquals(expected.atTime(8, 30), result.lessons().get(0).starts());
        assertEquals(expected.plusDays(1).atTime(11, 0), result.lessons().get(1).starts());
    }

    @Test
    public void letsTheUserConfirmOneDisplayedWeekWithoutGuessingOtherWeeks() {
        PortalSchedule.Row row = new PortalSchedule.Row("只显示星期", "", "", "Wed.", "", "第3-4节", "");
        PortalSchedule.Result unresolved = PortalSchedule.build(Collections.singletonList(row), "我的课表",
                null, PortalSchedule.Campus.LONGHU, TERM);
        assertTrue(unresolved.needsWeekDate());
        PortalSchedule.Result resolved = PortalSchedule.build(Collections.singletonList(row), "我的课表",
                null, PortalSchedule.Campus.LONGHU, TERM, TERM.plusWeeks(3));
        assertEquals(1, resolved.lessons().size());
        assertEquals(TERM.plusWeeks(3).plusDays(2).atTime(10, 30), resolved.lessons().get(0).starts());
    }

    private static Lesson lesson(String title, LocalDate day, Lesson.Source source) {
        return new Lesson(title, "", day.atTime(8, 30), day.atTime(10, 10), source);
    }
}
