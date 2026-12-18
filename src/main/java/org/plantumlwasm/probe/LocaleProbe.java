// PROVENANCE: home-grown debug and test tool (wasm-vs-JVM differential). Category: GLUE (test).
//
// The `locales` probe: for each locale of its input (comma-separated language
// tags), what the locale-sensitive JDK APIs PlantUML can reach return:
// SimpleDateFormat over every pattern letter, the DateFormat styles, the date
// symbols, the names of time zones, java.time day and month names, number
// formats and symbols, String.format, and case mapping with and without an
// explicit locale. A tag becomes `new Locale(language, country, variant)`, as
// WasmEntry builds the locale the host passes. tests/LocaleCases.java compares
// the JVM output (the JDK of the reference CLI) with the wasm output, line by
// line.
package org.plantumlwasm.probe;

import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class LocaleProbe {
    private LocaleProbe() {}

    /** 1970-01-01, 2002-02-08 09:04:05.123, 2026-12-31 23:59:59, 1938-04-24 22:13:20, 1980-01-01 (UTC). */
    static final long[] INSTANTS = {0L, 1012899845123L, 1798761599000L, -1000000000000L, 315532800000L};

    static final String[] PATTERNS = {
        "G yyyy yy y MMMM MMM MM M LLLL LLL d dd D F w W Y u",
        "EEEE EEE E u a H HH k K h hh m mm s ss S SSS",
        "EEEE d MMMM yyyy",
        "dd/MM/yy HH:mm",
        "z zzzz Z",
    };

    /** Zones with names, without names (computed from the offsets), with a
     *  daylight time that is not +1 h or that is negative, and custom ids. */
    static final String[] ZONES = {"Europe/Paris", "Europe/London", "Europe/Dublin", "America/New_York",
        "America/St_Johns", "America/Sao_Paulo", "America/Argentina/Buenos_Aires", "America/Indiana/Knox",
        "Asia/Tokyo", "Asia/Kolkata", "Asia/Kathmandu", "Asia/Shanghai", "Australia/Sydney",
        "Australia/Lord_Howe", "Pacific/Chatham", "Africa/Casablanca", "Antarctica/Troll", "Etc/GMT+5",
        "GMT+05:30", "UTC"};

    /** 2026-01-15 and 2026-07-15, 12:00 UTC. */
    static final long[] ZONE_INSTANTS = {1768478400000L, 1784116800000L};

    static final String[] CASE_TEXTS = {
        "TITLE İSTANBUL I İ ı i DIYARBAKIR",
        "ΟΔΟΣ ΣΑΣ ΑΣ. Σ Σa ΣΑΣΑΣ",
        "Straße ŉ ǰ ﬁ ﬃ ẞ ΐ",
        "ÌÍĨ İ J́ Į̀ i̇ Ì",
        "ǅ ǈ ǋ École ÿ Ÿ",
        "ΣΑΣ'Σ ΣΑΣ.ΣΑΣ Σ-Σ ΑΣ1 ΑΣ\u0301 ΑΣ\u0301Α",
        "ภาษาΣ ΑΣภาษา ไทยΑΣ ΑΣไทย",
        "I\u0300 I\u0316\u0301 J\u0303\u0301 Į\u0303 i\u0307\u0300 I\u0307 İ\u0307",
        "\uD835\uDD38Σ \uD801\uDC00\uD801\uDC28 ΑΣ\uD835\uDD38 \uD801\uDC00Σ",
        "ŉ ǰ ΐ ΰ և ﬀ ﬆ ᾳ ᾼ ῳ ᾈ ẞ ß",
        "\uD800Σ ΑΣ\uDC00 ΑΣ\uD800",
    };

    /** The probe output for `input`, a comma-separated list of language tags. */
    public static String run(String input) {
        Locale saved = Locale.getDefault();
        StringBuilder sb = new StringBuilder();
        try {
            for (String tag : input.split(",")) {
                tag = tag.strip();
                if (tag.isEmpty()) continue;
                // As WasmEntry.applyLocale builds the locale the host passes.
                String[] parts = tag.split("[-_]");
                Locale l = new Locale(parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "");
                sb.append("## ").append(tag).append('\n');
                section(sb, "dates", () -> dates(l));
                section(sb, "styles", () -> styles(l));
                section(sb, "symbols", () -> symbols(l));
                section(sb, "zones", () -> zones(l));
                section(sb, "default", () -> defaults(l));
                section(sb, "numbers", () -> numbers(l));
                section(sb, "format", () -> format(l));
                section(sb, "case", () -> cases(l));
            }
        } finally {
            Locale.setDefault(saved);
        }
        return sb.toString();
    }

    interface Part { String get() throws Exception; }

    static void section(StringBuilder sb, String name, Part part) {
        String out;
        try {
            out = part.get();
        } catch (Throwable t) {
            out = "EXCEPTION " + t.getClass().getName() + ": " + t.getMessage() + "\n";
        }
        sb.append("# ").append(name).append('\n').append(out);
    }

    static String dates(Locale l) {
        StringBuilder sb = new StringBuilder();
        for (String p : PATTERNS) {
            SimpleDateFormat f = new SimpleDateFormat(p, l);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            for (long t : INSTANTS) sb.append(p).append(" => ").append(f.format(new Date(t))).append('\n');
        }
        return sb.toString();
    }

    static String zones(Locale l) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm z zzzz Z", l);
        for (String id : ZONES) {
            f.setTimeZone(TimeZone.getTimeZone(id));
            for (long t : ZONE_INSTANTS) sb.append(id).append(" => ").append(f.format(new Date(t))).append('\n');
        }
        return sb.toString();
    }

    static String styles(Locale l) {
        StringBuilder sb = new StringBuilder();
        for (int s = DateFormat.FULL; s <= DateFormat.SHORT; s++) {
            DateFormat d = DateFormat.getDateInstance(s, l);
            DateFormat t = DateFormat.getTimeInstance(s, l);
            DateFormat dt = DateFormat.getDateTimeInstance(s, s, l);
            for (DateFormat f : new DateFormat[] {d, t, dt}) f.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date when = new Date(INSTANTS[1]);
            sb.append(s).append(": ").append(d.format(when)).append(" | ").append(t.format(when))
                    .append(" | ").append(dt.format(when)).append('\n');
        }
        return sb.toString();
    }

    static String symbols(Locale l) {
        DateFormatSymbols s = DateFormatSymbols.getInstance(l);
        return "months " + String.join("|", s.getMonths()) + "\n"
                + "shortMonths " + String.join("|", s.getShortMonths()) + "\n"
                + "weekdays " + String.join("|", s.getWeekdays()) + "\n"
                + "shortWeekdays " + String.join("|", s.getShortWeekdays()) + "\n"
                + "eras " + String.join("|", s.getEras()) + "\n"
                + "ampm " + String.join("|", s.getAmPmStrings()) + "\n";
    }

    /** What PlantUML calls: the default locale set, then the constructors
     *  and methods that take it (SimpleDateFormat(pattern), DateFormat's
     *  default instances, DecimalFormat(pattern), String.format(fmt, ...)). */
    static String defaults(Locale l) {
        Locale.setDefault(l);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder();
        Date when = new Date(INSTANTS[1]);
        for (String p : PATTERNS) sb.append(p).append(" => ").append(new SimpleDateFormat(p).format(when)).append('\n');
        sb.append("getDateInstance ").append(DateFormat.getDateInstance().format(when)).append('\n');
        sb.append("getDateTimeInstance ").append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(when)).append('\n');
        sb.append("decimal ").append(new DecimalFormat("000").format(7)).append(" | ")
                .append(new DecimalFormat("#,##0.###").format(-1234567.8915)).append(" | ")
                .append(new DecimalFormat("0.00").format(0.125)).append('\n');
        // A half at the first rounded digit, then trailing zeros (DigitList).
        sb.append("half ").append(new DecimalFormat("0.00").format(new java.math.BigDecimal("0.0050"))).append(" | ")
                .append(new DecimalFormat("0.00").format(new java.math.BigDecimal("0.0150"))).append(" | ")
                .append(new DecimalFormat("0.0").format(new java.math.BigDecimal("0.0500"))).append(" | ")
                .append(new DecimalFormat("0.000").format(new java.math.BigDecimal("-0.00050"))).append('\n');
        sb.append("format ").append(String.format("%d %,d %.4f %.2f %e %s", 1234567, -1234567, 135.40625, 1.005, 0.000123, "x")).append('\n');
        return sb.toString();
    }

    static String numbers(Locale l) {
        DecimalFormatSymbols s = DecimalFormatSymbols.getInstance(l);
        StringBuilder sb = new StringBuilder();
        sb.append("symbols zero=").append(s.getZeroDigit()).append(" group=").append(s.getGroupingSeparator())
                .append(" decimal=").append(s.getDecimalSeparator()).append(" minus=").append(s.getMinusSign())
                .append(" percent=").append(s.getPercent()).append(" permill=").append(s.getPerMill())
                .append(" exp=").append(s.getExponentSeparator()).append(" inf=").append(s.getInfinity())
                .append(" nan=").append(s.getNaN()).append('\n');
        NumberFormat n = NumberFormat.getInstance(l);
        sb.append("number ").append(n.format(1234567.891)).append(" | ").append(n.format(-0.5))
                .append(" | ").append(n.format(42)).append('\n');
        sb.append("integer ").append(NumberFormat.getIntegerInstance(l).format(-1234567)).append('\n');
        sb.append("percent ").append(NumberFormat.getPercentInstance(l).format(0.256)).append('\n');
        sb.append("pattern ").append(new DecimalFormat("#,##0.00;(#)", s).format(-9876.5))
                .append(" | ").append(new DecimalFormat("0.###E0", s).format(123456)).append('\n');
        return sb.toString();
    }

    static String format(Locale l) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(l, "%d %05d %,d %+d %(d", 1234567, 42, -1234567, 7, -8)).append('\n');
        sb.append(String.format(l, "%.3f %,.2f %10.4f %08.2f %.0f", 3.14159, 1234567.891, -2.5, 3.5, 2.5)).append('\n');
        sb.append(String.format(l, "%e %.2E %12.3e", 12345.678, 0.000123, -6.02e23)).append('\n');
        sb.append(String.format(l, "%x %X %o %s %S %c %b %%", 255, 255, 8, "Abc", "Abc", 'z', true)).append('\n');
        return sb.toString();
    }

    static String cases(Locale l) {
        StringBuilder sb = new StringBuilder();
        for (String s : CASE_TEXTS) {
            sb.append("lower ").append(s.toLowerCase(l)).append('\n');
            sb.append("upper ").append(s.toUpperCase(l)).append('\n');
        }
        // The default locale (what PlantUML's toLowerCase() calls use).
        Locale.setDefault(l);
        for (String s : CASE_TEXTS) {
            sb.append("default lower ").append(s.toLowerCase()).append('\n');
            sb.append("default upper ").append(s.toUpperCase()).append('\n');
        }
        return sb.toString();
    }
}
