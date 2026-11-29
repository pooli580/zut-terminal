package org.zutcampus.app;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class CalendarImportTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 28);

    @Test
    public void importsWeeklyClassAndHonorsSkippedWeek() throws IOException {
        String file = calendar("BEGIN:VEVENT", "SUMMARY:计算机", " 视觉", "LOCATION:教学楼\\,302",
                "DTSTART;TZID=Asia/Shanghai:20261102T080000", "DTEND;TZID=Asia/Shanghai:20261102T095000",
                "RRULE:FREQ=WEEKLY;COUNT=4;BYDAY=MO", "EXDATE;TZID=Asia/Shanghai:20261109T080000", "END:VEVENT");
        CalendarImport.Result result = CalendarImport.read(new StringReader(file), TODAY);
        assertEquals(0, result.skipped());
        assertEquals(3, result.lessons().size());
        assertEquals(Arrays.asList(2, 16, 23), Arrays.asList(
                result.lessons().get(0).starts().getDayOfMonth(),
                result.lessons().get(1).starts().getDayOfMonth(),
                result.lessons().get(2).starts().getDayOfMonth()));
        assertEquals("计算机视觉", result.lessons().get(0).title());
        assertEquals("教学楼,302", result.lessons().get(0).room());
        assertEquals(LocalDateTime.of(2026, 11, 2, 9, 50), result.lessons().get(0).ends());
    }

    @Test
    public void readsUtcInCampusTimeAndOmitsCancelledEvents() throws IOException {
        String file = calendar("BEGIN:VEVENT", "SUMMARY:高等数学", "DTSTART:20261127T160000Z",
                "DURATION:PT90M", "END:VEVENT", "BEGIN:VEVENT", "SUMMARY:已取消",
                "DTSTART:20261128T100000", "STATUS:CANCELLED", "END:VEVENT");
        CalendarImport.Result result = CalendarImport.read(new StringReader(file), TODAY);
        assertEquals(1, result.skipped());
        assertEquals(1, result.lessons().size());
        assertEquals(LocalDateTime.of(2026, 11, 28, 0, 0), result.lessons().get(0).starts());
        assertEquals(LocalDateTime.of(2026, 11, 28, 1, 30), result.lessons().get(0).ends());
    }

    @Test
    public void rejectsIncompleteCalendar() {
        assertThrows(IOException.class,
                () -> CalendarImport.read(new StringReader("BEGIN:VCALENDAR\nBEGIN:VEVENT"), TODAY));
    }

    private static String calendar(String... lines) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" + String.join("\r\n", lines) + "\r\nEND:VCALENDAR\r\n";
    }
}
