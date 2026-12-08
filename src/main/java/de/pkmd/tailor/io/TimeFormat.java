package de.pkmd.tailor.io;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static de.pkmd.tailor.Messages.tr;

/**
 * A way log lines write their time stamp: finds it near the start of a line and turns it into
 * microseconds since 1970 (UTC). A time stamp without an offset is local time in the zone given.
 * <p>
 * The formats {@link #BUILT_IN} cover ISO 8601 and the usual variants, log4j, syslog and the
 * Apache access log; {@link #ofPattern} makes one from Java's date pattern letters.
 * {@link #detect} picks the one most lines of a file have.
 */
public abstract class TimeFormat {

    /** No time stamp found. */
    public static final long NONE = Long.MIN_VALUE;
    /** The time stamp must start within this many characters of the line start. */
    public static final int SEARCH_CHARS = 100;
    /** Lines read from the start of a file to detect its format. */
    public static final int DETECT_LINES = 200;

    private static final String MONTHS = "(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)";
    private static final String FRACTION = "(?:[.,](\\d{1,9}))?";

    private final String name;
    private final Pattern pattern;
    final ZoneId zone;

    private TimeFormat(String name, Pattern pattern, ZoneId zone) {
        this.name = name;
        this.pattern = pattern;
        this.zone = zone;
    }

    /** The built-in formats, in the zone given for time stamps without an offset. */
    public static List<TimeFormat> builtIn(ZoneId zone) {
        return List.of(
                new Fields("ISO", "(?<!\\d)(\\d{4})-(\\d{2})-(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})" + FRACTION
                        + "(Z|[+-]\\d{2}(?::?\\d{2})?)?(?![\\d:])", zone, 1, 2, 3, false),
                new Fields("yyyy/MM/dd", "(?<!\\d)(\\d{4})/(\\d{2})/(\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})" + FRACTION
                        + "(?![\\d:])", zone, 1, 2, 3, false),
                new Fields("dd.MM.yyyy", "(?<![\\d.])(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})[ ,]+(\\d{1,2}):(\\d{2}):(\\d{2})"
                        + FRACTION + "(?![\\d:])", zone, 3, 2, 1, false),
                new Fields("log4j", "(?<!\\d)(\\d{1,2}) " + MONTHS + " (\\d{4}) (\\d{2}):(\\d{2}):(\\d{2})" + FRACTION
                        + "(?![\\d:])", zone, 3, 2, 1, true),
                new Fields("syslog", "(?<![\\p{L}\\d])" + MONTHS + " {1,2}(\\d{1,2}) (\\d{2}):(\\d{2}):(\\d{2})"
                        + "(?:\\.(\\d{1,9}))?(?![\\d:])", zone, 0, 1, 2, true),
                new Fields("Apache", "(?<=\\[)(\\d{2})/" + MONTHS + "/(\\d{4}):(\\d{2}):(\\d{2}):(\\d{2})" + FRACTION
                        + "(?: ([+-]\\d{4}))?(?=\\])", zone, 3, 2, 1, true));
    }

    public static final List<TimeFormat> BUILT_IN = builtIn(ZoneId.systemDefault());

    /**
     * A format from a pattern of Java's date letters, such as {@code dd.MM.yy HH:mm:ss,SSS}.
     * Month and day names are English.
     *
     * @throws IllegalArgumentException if the pattern is invalid or has no time stamp letters
     */
    public static TimeFormat ofPattern(String pattern, ZoneId zone) {
        return new Custom(pattern, zone);
    }

    public static TimeFormat ofPattern(String pattern) {
        return ofPattern(pattern, ZoneId.systemDefault());
    }

    /**
     * The built-in format most of {@code lines} have a time stamp in, or null if none has one.
     * Of formats found in as many lines, the first in {@link #builtIn} wins.
     */
    public static TimeFormat detect(List<String> lines, List<TimeFormat> formats) {
        TimeFormat best = null;
        int bestCount = 0;
        for (TimeFormat f : formats) {
            int n = 0;
            for (String line : lines) {
                if (f.find(line) != null) {
                    n++;
                }
            }
            if (n > bestCount) {
                best = f;
                bestCount = n;
            }
        }
        return best;
    }

    /** Name of a built-in format, or the pattern of a custom one. */
    public String name() {
        return name;
    }

    /** True for a format made with {@link #ofPattern}. */
    public boolean isCustom() {
        return this instanceof Custom;
    }

    /** False if the time stamps have no year, which then comes from the file's date. */
    public abstract boolean hasYear();

    /** Start and end of the time stamp in {@code line}, or null if it has none. */
    public final int[] find(CharSequence line) {
        Matcher m = matcher(line);
        return m == null ? null : new int[]{m.start(), m.end()};
    }

    /** The time stamp found in {@code line} as written there, or null. */
    public final String text(CharSequence line) {
        Matcher m = matcher(line);
        return m == null ? null : m.group();
    }

    /**
     * Microseconds since 1970 of the time stamp in {@code line}, or {@link #NONE}.
     *
     * @param year the year if the time stamp has none
     */
    public final long parse(CharSequence line, int year) {
        Matcher m = matcher(line);
        if (m == null) {
            return NONE;
        }
        try {
            return parse(m, year);
        } catch (DateTimeException | NumberFormatException e) {
            return NONE;
        }
    }

    abstract long parse(Matcher m, int year);

    private Matcher matcher(CharSequence line) {
        Matcher m = pattern.matcher(line);
        m.region(0, Math.min(line.length(), SEARCH_CHARS + 64));
        m.useTransparentBounds(true);
        return m.find() && m.start() <= SEARCH_CHARS ? m : null;
    }

    @Override
    public String toString() {
        return name;
    }

    // ------------------------------------------------------------------ helpers

    /** Microseconds since 1970 of a local date and time in {@code zone}, or with a fixed offset. */
    static long micros(LocalDateTime t, ZoneOffset offset, ZoneId zone, long microOfSecond) {
        long seconds = offset != null ? t.toEpochSecond(offset) : ZonedDateTime.of(t, zone).toEpochSecond();
        return seconds * 1_000_000 + microOfSecond;
    }

    static long fractionMicros(String digits) {
        if (digits == null || digits.isEmpty()) {
            return 0;
        }
        String d = digits.length() > 6 ? digits.substring(0, 6) : digits;
        long v = Long.parseLong(d);
        for (int i = d.length(); i < 6; i++) {
            v *= 10;
        }
        return v;
    }

    static int month(String name) {
        return switch (name.substring(0, 3).toLowerCase(Locale.ROOT)) {
            case "jan" -> 1;
            case "feb" -> 2;
            case "mar" -> 3;
            case "apr" -> 4;
            case "may" -> 5;
            case "jun" -> 6;
            case "jul" -> 7;
            case "aug" -> 8;
            case "sep" -> 9;
            case "oct" -> 10;
            case "nov" -> 11;
            case "dec" -> 12;
            default -> throw new NumberFormatException(name);
        };
    }

    static ZoneOffset offset(String s) {
        if (s == null || s.isEmpty()) {
            return null;
        }
        if (s.equals("Z")) {
            return ZoneOffset.UTC;
        }
        String d = s.replace(":", "");
        int sign = d.charAt(0) == '-' ? -1 : 1;
        int h = Integer.parseInt(d.substring(1, 3));
        int min = d.length() >= 5 ? Integer.parseInt(d.substring(3, 5)) : 0;
        return ZoneOffset.ofTotalSeconds(sign * (h * 3600 + min * 60));
    }

    // ------------------------------------------------------------------ built-in formats

    /**
     * A built-in format: groups for year, month and day in the order given (0: no year), then
     * hour, minute, second, fraction and offset.
     */
    private static final class Fields extends TimeFormat {
        private final int yearGroup;
        private final int monthGroup;
        private final int dayGroup;
        private final boolean monthNames;

        Fields(String name, String regex, ZoneId zone, int yearGroup, int monthGroup, int dayGroup,
               boolean monthNames) {
            super(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE), zone);
            this.yearGroup = yearGroup;
            this.monthGroup = monthGroup;
            this.dayGroup = dayGroup;
            this.monthNames = monthNames;
        }

        @Override
        public boolean hasYear() {
            return yearGroup > 0;
        }

        @Override
        long parse(Matcher m, int year) {
            int y = yearGroup > 0 ? Integer.parseInt(m.group(yearGroup)) : year;
            String mo = m.group(monthGroup);
            int month = monthNames ? month(mo) : Integer.parseInt(mo);
            int day = Integer.parseInt(m.group(dayGroup));
            int g = Math.max(Math.max(yearGroup, monthGroup), dayGroup);
            int hour = Integer.parseInt(m.group(g + 1));
            int minute = Integer.parseInt(m.group(g + 2));
            int second = Integer.parseInt(m.group(g + 3));
            long micro = fractionMicros(m.group(g + 4));
            ZoneOffset off = m.groupCount() >= g + 5 ? offset(m.group(g + 5)) : null;
            LocalDateTime t = LocalDateTime.of(y, month, day, hour, minute, Math.min(second, 59));
            return micros(t, off, zone, micro);
        }
    }

    // ------------------------------------------------------------------ custom formats

    /** A format from Java's date pattern letters; the regex to find it is made from the letters. */
    private static final class Custom extends TimeFormat {
        private final DateTimeFormatter formatter;
        private final boolean hasYear;
        /** The formatter with a default year, for patterns without one; the last one used. */
        private volatile YearFormatter withYear;

        private record YearFormatter(int year, DateTimeFormatter formatter) {
        }

        Custom(String pattern, ZoneId zone) {
            super(pattern, compile(pattern), zone);
            hasYear = pattern.replaceAll("'[^']*'", "").matches(".*[yuY].*");
            // spaces may be repeated, as in syslog's "Dec  8"; the text is parsed with single ones
            formatter = new DateTimeFormatterBuilder().parseCaseInsensitive()
                    .appendPattern(pattern.replaceAll(" +", " ")).toFormatter(Locale.ENGLISH);
        }

        @Override
        public boolean hasYear() {
            return hasYear;
        }

        @Override
        long parse(Matcher m, int year) {
            DateTimeFormatter f = formatter;
            if (!hasYear) {
                YearFormatter y = withYear;
                if (y == null || y.year() != year) {
                    y = new YearFormatter(year, new DateTimeFormatterBuilder().append(formatter)
                            .parseDefaulting(ChronoField.YEAR, year).toFormatter(Locale.ENGLISH));
                    withYear = y;
                }
                f = y.formatter();
            }
            TemporalAccessor t;
            try {
                t = f.parseBest(m.group().replaceAll(" +", " "), ZonedDateTime::from, LocalDateTime::from,
                        LocalDate::from);
            } catch (DateTimeParseException e) {
                return NONE;
            }
            if (t instanceof ZonedDateTime z) {
                return z.toEpochSecond() * 1_000_000 + z.getNano() / 1000;
            }
            LocalDateTime l = t instanceof LocalDateTime ldt ? ldt : ((LocalDate) t).atStartOfDay();
            return micros(l, null, zone, l.getNano() / 1000);
        }

        /** A regex finding what {@code pattern} writes. */
        private static Pattern compile(String pattern) {
            if (pattern == null || pattern.isBlank()) {
                throw new IllegalArgumentException(tr("timeFormat.empty"));
            }
            try {
                DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(e.getMessage(), e);
            }
            StringBuilder re = new StringBuilder();
            boolean letters = false;
            int i = 0;
            while (i < pattern.length()) {
                char c = pattern.charAt(i);
                if (c == '\'') {
                    int end = pattern.indexOf('\'', i + 1);
                    if (end < 0) {
                        throw new IllegalArgumentException(tr("timeFormat.unclosedQuote"));
                    }
                    re.append(end == i + 1 ? "'" : Pattern.quote(pattern.substring(i + 1, end)));
                    i = end + 1;
                    continue;
                }
                if (c == '[' || c == ']') {
                    throw new IllegalArgumentException(tr("timeFormat.optional"));
                }
                int n = 1;
                while (i + n < pattern.length() && pattern.charAt(i + n) == c) {
                    n++;
                }
                if (Character.isLetter(c)) {
                    re.append(letterRegex(c, n));
                    letters = true;
                } else if (c == ' ') {
                    re.append(" +");
                } else {
                    re.append(Pattern.quote(pattern.substring(i, i + n)));
                }
                i += n;
            }
            if (!letters) {
                throw new IllegalArgumentException(tr("timeFormat.noLetters"));
            }
            String r = re.toString();
            if (Character.isDigit(firstDigitLetter(pattern))) {
                r = "(?<!\\d)" + r;
            }
            try {
                return Pattern.compile(r, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException(e.getMessage(), e);
            }
        }

        /** '0' if the pattern starts with a numeric field, so that the match does not start inside a number. */
        private static char firstDigitLetter(String pattern) {
            char c = pattern.isEmpty() ? ' ' : pattern.charAt(0);
            return "yuMdDHhkKmsSn".indexOf(c) >= 0 ? '0' : ' ';
        }

        private static String letterRegex(char c, int n) {
            return switch (c) {
                case 'y', 'u', 'Y' -> n == 2 ? "\\d{2}" : "\\d{4}";
                case 'M', 'L' -> n == 1 ? "\\d{1,2}" : n == 2 ? "\\d{2}" : n == 3 ? "\\p{L}{3}" : "\\p{L}+";
                case 'd' -> n == 1 ? "\\d{1,2}" : "\\d{2}";
                case 'D' -> n == 1 ? "\\d{1,3}" : "\\d{" + n + ",3}";
                case 'H', 'h', 'k', 'K', 'm', 's' -> n == 1 ? "\\d{1,2}" : "\\d{2}";
                case 'S' -> "\\d{" + n + "}";
                case 'n' -> "\\d{1,9}";
                case 'a' -> "[AP]M";
                case 'E', 'e', 'c' -> "\\p{L}+";
                case 'X', 'x' -> "(?:Z|[+-]\\d{2}(?::?\\d{2})?)";
                case 'Z' -> n <= 3 ? "[+-]\\d{4}" : n == 4 ? "(?:GMT|UTC)?(?:[+-]\\d{2}:\\d{2})?|Z" : "Z|[+-]\\d{2}:\\d{2}";
                case 'z', 'V', 'O', 'v' -> "[\\p{L}/_+\\-:\\d]+";
                case 'G' -> "\\p{L}+";
                default -> throw new IllegalArgumentException(tr("timeFormat.letter", c));
            };
        }
    }
}
