package de.pkmd.tailor.ui;

import static de.pkmd.tailor.Messages.tr;

final class Format {

    private Format() {
    }

    /** A size in bytes, e.g. "1.5 MB", in the user's language. */
    static String bytes(long n) {
        if (n < 1024) {
            return n + " " + tr("unit.B");
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = n;
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        return String.format(v < 10 ? "%.2f %s" : v < 100 ? "%.1f %s" : "%.0f %s", v, tr("unit." + units[u]));
    }

    /** A count with the user's digit grouping, e.g. "1,234,567" or "1.234.567". */
    static String count(long n) {
        return String.format("%,d", n);
    }
}
