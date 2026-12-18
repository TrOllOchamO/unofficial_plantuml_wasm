// PROVENANCE: own code. Category: GLUE (locale data access of the java.text ports).
//
// The ported java.text classes (org.plantumlwasm.port.text) read their
// locale data here, in place of the JDK's LocaleProviderAdapter,
// LocaleResources, TimeZoneNameUtility and CalendarDataUtility. The data is
// the JDK's own, taken by build-tools/JdkLocaleDataGenerator.java from the
// JDK of the reference CLI (embed.JdkLocaleData): each record is what those
// JDK classes return for one locale, already resolved. A locale is looked
// up as the JDK's resource bundles are: language_COUNTRY_VARIANT, then
// language_COUNTRY, then language, then the root; the week data of a
// country the JDK has no locale for comes from the country, as
// CalendarDataUtility takes it.
package org.plantumlwasm.locale;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.plantumlwasm.embed.JdkLocaleData;

public final class JdkLocales {
    private JdkLocales() {}

    static final char SEP = '\u001f', NUL = '\u0000';
    static final Map<String, Map<String, String>> RECORDS = new HashMap<>();

    /** The record of `key` (Locale.toString form), or null. */
    static Map<String, String> record(String key) {
        Map<String, String> r = RECORDS.get(key);
        if (r != null) return r;
        int i = Arrays.binarySearch(JdkLocaleData.KEYS, key);
        if (i < 0) return null;
        r = new HashMap<>();
        for (String line : JdkLocaleData.record(i).split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) r.put(line.substring(0, eq), line.substring(eq + 1));
        }
        RECORDS.put(key, r);
        return r;
    }

    /** The record of the locale, by the JDK's candidate order. */
    static Map<String, String> of(Locale l) {
        String lang = l.getLanguage(), country = l.getCountry(), variant = l.getVariant();
        String[] keys = {lang + "_" + country + "_" + variant, lang + "_" + country, lang, ""};
        for (String k : keys) {
            if (k.endsWith("_") || k.startsWith("_")) continue;
            Map<String, String> r = record(k);
            if (r != null) return r;
        }
        return record("");
    }

    static String value(String s) {
        return s == null || s.equals(String.valueOf(NUL)) ? null : s;
    }

    static String[] array(String s) {
        if (s == null) return null;
        String[] a = s.split(String.valueOf(SEP), -1);
        for (int i = 0; i < a.length; i++) a[i] = value(a[i]);
        return a;
    }

    /** LocaleResources.getDecimalFormatSymbolsData: {numberElements, intl, symbol}. */
    public static Object[] decimalFormatSymbolsData(Locale l) {
        Map<String, String> r = of(l);
        return new Object[] {array(r.get("dfs.numberElements")), value(r.get("dfs.intlCurrencySymbol")),
                value(r.get("dfs.currencySymbol"))};
    }

    /** {intlCurrencySymbol, currencySymbol, currency code or null, the
     *  currency's default fraction digits or null} that DecimalFormatSymbols
     *  settles on for the locale. */
    public static String[] currency(Locale l) {
        return array(of(l).get("dfs.currency"));
    }

    /** The locales of the data (the JDK's available locales of the build). */
    public static Locale[] availableLocales() {
        java.util.List<Locale> list = new java.util.ArrayList<>();
        for (String k : JdkLocaleData.KEYS) {
            if (k.startsWith("@")) continue;
            String[] p = k.split("_", -1);
            list.add(new Locale(p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : ""));
        }
        return list.toArray(new Locale[0]);
    }

    /** LocaleResources.getNumberPatterns. */
    public static String[] numberPatterns(Locale l) {
        return array(of(l).get("numberPatterns"));
    }

    /** LocaleResources.getDateTimePattern for the locale's own calendar. */
    public static String dateTimePattern(int timeStyle, int dateStyle, Locale l) {
        return value(of(l).get("dateTimePattern." + timeStyle + "." + dateStyle));
    }

    /** The date format bundle entries DateFormatSymbols reads. */
    public static boolean containsKey(Locale l, String key) {
        Map<String, String> r = of(l);
        return r.containsKey("dfd." + key) || r.containsKey("dfd.s." + key);
    }

    public static String[] stringArray(Locale l, String key) {
        return array(of(l).get("dfd." + key));
    }

    public static String string(Locale l, String key) {
        return value(of(l).get("dfd.s." + key));
    }

    /** CalendarDataUtility.retrieveFieldValueName(calendarType, field, value,
     *  style, locale), or null. */
    public static String fieldValueName(String calendarType, int field, int value, int style, Locale l) {
        String[] names = array(of(l).get("cdu." + calendarType + "." + field + "." + style));
        if (names == null) return null;
        int i = value - Integer.parseInt(names[0]);
        return i >= 0 && i + 1 < names.length ? names[i + 1] : null;
    }

    /** CalendarDataUtility.retrieveFieldValueNames(calendarType, field,
     *  style, locale), or null. */
    public static Map<String, Integer> fieldValueNames(String calendarType, int field, int style, Locale l) {
        String[] entries = array(of(l).get("cdus." + calendarType + "." + field + "." + style));
        if (entries == null) return null;
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < entries.length; i += 2) m.put(entries[i], Integer.valueOf(entries[i + 1]));
        return m;
    }

    /** TimeZoneNameUtility.retrieveDisplayName(id, daylight, style, locale):
     *  the name in the JDK's data, or null where TimeZone.getDisplayName
     *  computes one from the zone's offsets. A locale with a country only
     *  holds the zones whose names differ from its language's table. */
    public static String zoneName(String id, boolean daylight, int style, Locale l) {
        Map<String, String> r = of(l);
        String zone = zoneNumber(id);
        String line = zone == null ? null : zoneLine(r.get("zones"), zone);
        if (line == null && zone != null) line = zoneLine(r.get("zonesbase"), zone);
        String[] names = array(line);
        return names == null ? null : names[(daylight ? 2 : 0) + (style == java.util.TimeZone.LONG ? 1 : 0)];
    }

    /** The time the zone code takes for now (the date of the reference
     *  JDK's lib/tzdb.dat): the JDK reads its clock there, to pick the
     *  current standard offset of a zone and the current Japanese era. The
     *  wasm's clock is 0 unless a render pins it, and the zones cache what
     *  they compute; this date gives the CLI's present until a zone changes
     *  its standard offset or a new era begins. */
    public static long present() {
        return Long.parseLong(value(record("@regions").get("present")));
    }

    /** The reference JDK's lib/tzdb.dat. */
    public static byte[] tzdb() {
        Map<String, String> regions = record("@regions");
        return (byte[]) binary(value(regions.get("tzdb")))[1];
    }

    static Map<String, String> zoneNumbers;

    /** The number of a zone in the zone tables, or null for an id the JDK
     *  does not know. */
    static String zoneNumber(String id) {
        if (zoneNumbers == null) {
            Map<String, String> m = new HashMap<>();
            Map<String, String> regions = record("@regions");
            String[] ids = regions == null ? null : array(regions.get("tzids"));
            if (ids != null) for (int i = 0; i < ids.length; i++) m.put(ids[i], Integer.toString(i));
            zoneNumbers = m;
        }
        return zoneNumbers.get(id);
    }

    /** The names of a zone in a zone table, or null if the table has no line
     *  for it; "@n" stands for the names of zone n in the same table. */
    static String zoneLine(String table, String zone) {
        Map<String, String> t = table == null ? null : record("@zones:" + table);
        String line = t == null ? null : t.get(zone);
        return line != null && line.startsWith("@") ? t.get(line.substring(1)) : line;
    }

    /** ZoneOffset.of(TimeZoneNameUtility.explicitDstOffset(tzid))
     *  .getTotalSeconds() * 1_000, or null without an explicit offset. */
    public static Integer explicitDstOffsetMillis(String tzid) {
        Map<String, String> regions = record("@regions");
        String v = regions == null ? null : value(regions.get("dstoffset." + tzid));
        return v == null ? null : Integer.valueOf(v);
    }

    /** BreakIteratorProviderImpl's data for a word break iterator:
     *  {class name, rule file, rule data, dictionary file, dictionary data}
     *  (the dictionary only for a DictionaryBasedBreakIterator). */
    public static Object[] wordBreakData(Locale l) {
        Map<String, String> r = of(l);
        String[] classes = array(r.get("break.classes"));
        Object[] rule = binary(value(r.get("break.WordData")));
        Object[] dict = binary(value(r.get("break.WordDictionary")));
        return new Object[] {classes[0], rule[0], rule[1], dict[0], dict[1]};
    }

    /** {file name, bytes} of a binary record, or {null, null}. */
    static Object[] binary(String id) {
        if (id == null) return new Object[2];
        Map<String, String> b = record("@bin:" + id);
        int i = Arrays.binarySearch(JdkLocaleData.KEYS, "@data:" + id);
        return new Object[] {b.get("file"), JdkLocaleData.bytes(i)};
    }

    /** Calendar.getInstance(locale).getCalendarType(). */
    public static String calendarType(Locale l) {
        String t = value(of(l).get("calendarType"));
        return t == null ? "gregory" : t;
    }

    /** {firstDayOfWeek, minimalDaysInFirstWeek} of Calendar.getInstance(locale). */
    public static int[] week(Locale l) {
        String lang = l.getLanguage(), country = l.getCountry(), variant = l.getVariant();
        Map<String, String> r = record(lang + "_" + country + "_" + variant);
        if (r == null && !country.isEmpty()) r = record(lang + "_" + country);
        if (r == null && !country.isEmpty()) {
            Map<String, String> regions = record("@regions");
            String[] w = regions == null ? null : array(regions.get("week." + country));
            if (w != null) return new int[] {Integer.parseInt(w[0]), Integer.parseInt(w[1])};
        }
        if (r == null) r = of(l);
        String[] w = array(r.get("week"));
        return new int[] {Integer.parseInt(w[0]), Integer.parseInt(w[1])};
    }
}
