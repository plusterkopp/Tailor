package de.pkmd.tailor.io;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeFormatTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final List<TimeFormat> FORMATS = TimeFormat.builtIn(BERLIN);

    private static TimeFormat format(String name) {
        return FORMATS.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }

    /** Microseconds of a time in Berlin. */
    private static long berlin(int y, int mo, int d, int h, int mi, int s, long micro) {
        return LocalDateTime.of(y, mo, d, h, mi, s).atZone(BERLIN).toEpochSecond() * 1_000_000 + micro;
    }

    private static long utc(int y, int mo, int d, int h, int mi, int s, long micro) {
        return LocalDateTime.of(y, mo, d, h, mi, s).toEpochSecond(ZoneOffset.UTC) * 1_000_000 + micro;
    }

    @Test
    void isoInItsVariants() {
        TimeFormat iso = format("ISO");
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 123_000), iso.parse("2026-12-08 14:03:11,123 INFO x", 0));
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 123_000), iso.parse("[2026-12-08 14:03:11.123] INFO", 0));
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 0), iso.parse("2026-12-08T14:03:11 started", 0));
        assertEquals(utc(2026, 12, 8, 13, 3, 11, 120_000), iso.parse("2026-12-08T13:03:11.120Z GET /", 0));
        assertEquals(utc(2026, 12, 8, 13, 3, 11, 123_456), iso.parse("2026-12-08T14:03:11.123456789+01:00 x", 0));
        assertEquals(utc(2026, 12, 8, 19, 3, 11, 0), iso.parse("2026-12-08 14:03:11-0500 x", 0));
        assertEquals(TimeFormat.NONE, iso.parse("    at com.example.Main.run(Main.java:12)", 0));
        assertEquals(TimeFormat.NONE, iso.parse("2026-13-45 14:03:11 not a date", 0));
    }

    @Test
    void localTimeFollowsDaylightSaving() {
        TimeFormat iso = format("ISO");
        long winter = iso.parse("2026-01-15 12:00:00", 0);
        long summer = iso.parse("2026-07-15 12:00:00", 0);
        assertEquals(utc(2026, 1, 15, 11, 0, 0, 0), winter);
        assertEquals(utc(2026, 7, 15, 10, 0, 0, 0), summer);
    }

    @Test
    void otherBuiltInFormats() {
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 0), format("yyyy/MM/dd").parse("2026/12/08 14:03:11 x", 0));
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 500_000), format("dd.MM.yyyy").parse("08.12.2026 14:03:11,5 x", 0));
        assertEquals(berlin(2026, 12, 8, 4, 3, 11, 0), format("dd.MM.yyyy").parse("8.12.2026, 4:03:11 x", 0));
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 123_000),
                format("log4j").parse("08 Dec 2026 14:03:11,123 INFO", 0));
        assertEquals(berlin(2025, 12, 8, 14, 3, 11, 0), format("syslog").parse("Dec  8 14:03:11 host sshd[1]: x", 2025));
        assertEquals(utc(2026, 12, 8, 13, 3, 10, 0),
                format("Apache").parse("10.0.0.1 - - [08/Dec/2026:14:03:10 +0100] \"GET / HTTP/1.1\" 200", 0));
        assertFalse(format("syslog").hasYear());
        assertTrue(format("Apache").hasYear());
    }

    @Test
    void findsTheTimeStampOnlyNearTheStart() {
        TimeFormat iso = format("ISO");
        String line = "[worker-12] app.Service 2026-12-08 14:03:11 done";
        assertArrayEquals(new int[]{24, 43}, iso.find(line));
        assertEquals("2026-12-08 14:03:11", iso.text(line));
        String far = "x".repeat(TimeFormat.SEARCH_CHARS + 1) + " 2026-12-08 14:03:11";
        assertNull(iso.find(far));
        assertNull(format("Apache").find("[x] 2026-12-08 14:03:11"));
        assertArrayEquals(new int[]{11, 37}, format("Apache").find("1.2.3.4 - [08/Dec/2026:14:03:10 +0100] x"));
    }

    @Test
    void detectsTheFormatMostLinesHave() {
        List<String> lines = List.of(
                "Starting app",
                "2026-12-08 14:03:11,123 INFO started",
                "2026-12-08 14:03:12,001 ERROR failed",
                "java.lang.IllegalStateException: boom",
                "    at x.Y.z(Y.java:1)",
                "2026-12-08 14:03:13,500 INFO ok");
        assertEquals("ISO", TimeFormat.detect(lines, FORMATS).name());
        assertEquals("syslog", TimeFormat.detect(List.of("Dec  8 14:03:11 h a", "Dec  8 14:03:12 h b"), FORMATS).name());
        assertNull(TimeFormat.detect(List.of("no", "time", "here"), FORMATS));
    }

    @Test
    void customPatterns() {
        TimeFormat german = TimeFormat.ofPattern("dd.MM.yy HH:mm:ss,SSS", BERLIN);
        assertTrue(german.isCustom());
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 123_000), german.parse("I 08.12.26 14:03:11,123 x", 0));
        TimeFormat compact = TimeFormat.ofPattern("yyyyMMdd'T'HHmmss", BERLIN);
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 0), compact.parse("id=7 20261208T140311 x", 0));
        TimeFormat us = TimeFormat.ofPattern("MM/dd/yyyy hh:mm:ss a", BERLIN);
        assertEquals(berlin(2026, 12, 8, 14, 3, 11, 0), us.parse("12/08/2026 02:03:11 PM x", 0));
        TimeFormat noYear = TimeFormat.ofPattern("MMM d HH:mm:ss", BERLIN);
        assertFalse(noYear.hasYear());
        assertEquals(berlin(2024, 12, 8, 14, 3, 11, 0), noYear.parse("Dec  8 14:03:11 x", 2024));
        TimeFormat zoned = TimeFormat.ofPattern("yyyy-MM-dd HH:mm:ss XXX", BERLIN);
        assertEquals(utc(2026, 12, 8, 12, 3, 11, 0), zoned.parse("2026-12-08 14:03:11 +02:00", 0));
        assertEquals(TimeFormat.NONE, german.parse("no time stamp", 0));
    }

    @Test
    void invalidCustomPatterns() {
        assertThrows(IllegalArgumentException.class, () -> TimeFormat.ofPattern("", BERLIN));
        assertThrows(IllegalArgumentException.class, () -> TimeFormat.ofPattern("---", BERLIN));
        assertThrows(IllegalArgumentException.class, () -> TimeFormat.ofPattern("yyyy-MM-dd 'HH", BERLIN));
        assertThrows(IllegalArgumentException.class, () -> TimeFormat.ofPattern("bbbb", BERLIN));
    }
}
