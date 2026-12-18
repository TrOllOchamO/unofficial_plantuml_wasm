// PROVENANCE: in-house tool.
// Category: GLUE (build) + GENERATED embed data. Source-launch from the root,
// on the JDK of the reference CLI (the toolchain image), with
//   --add-exports java.base/sun.util.locale.provider=ALL-UNNAMED
//   --add-exports java.base/sun.util.resources=ALL-UNNAMED
// `java build-tools/JdkLocaleDataGenerator.java <OUT_JAVA> <feature.locales> [jdk version]`
// (the JDK version only enters GeneratorsDriver's stamp).
//
// The locale data the JDK's java.text classes read, taken from the JDK
// itself: for the root locale, every language of feature.locales and every
// locale the JDK has for those languages (language, country, variant: the
// host passes no script and no extension), the raw data of
// sun.util.locale.provider.LocaleResources (decimal format symbols, number
// patterns, date-time patterns), the DateFormatSymbols entries of the date
// format bundle, the names of the calendar fields (CalendarDataUtility), the
// calendar type, the names of every time zone, and the week data. The ported
// classes (org.plantumlwasm.port.text, org.plantumlwasm.port.util) read it through org.plantumlwasm.embed.JdkLocaleData in place of the
// JDK's locale providers, so the data is the JDK's by construction.
//
// Layout of JdkLocaleData.res.bin (UTF-8, then brotli): one record per locale, records
// sorted by key; a record is "key=value" lines, an array value joins its
// elements with U+001F, a null element is U+0000. Identical records are
// stored once; the key "@regions" holds the week data of every region, the
// explicit metazone DST offsets of the zones, the zone ids and the date the
// zone code takes for now, and a key
// "@zones:<n>" a table of zone names, which a locale names in "zones".
// A binary resource (break iterator data, the time zone rules of lib/tzdb.dat,
// which "tzdb" in "@regions" names) is a "@bin:<id>" record holding
// "file=<name>", and its bytes, as they are, under the key "@data:<id>".
// GATE: feature.locales=none keeps the root record (with its zone names) and the
// regions (with the time zone rules) alone.
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;

public final class JdkLocaleDataGenerator {

    static final String PKG = "org.plantumlwasm.embed";
    static final char SEP = '\u001f', NUL = '\u0000';
    /** The DateFormatSymbols.initializeData keys of the date format bundle. */
    static final String[] DFS_KEYS = {"Eras", "long.Eras", "short.Eras", "MonthNames", "MonthAbbreviations",
            "AmPmMarkers", "DateTimePatternChars", "DayNames", "DayAbbreviations"};
    /** Calendar.getDisplayName styles: SHORT/LONG/NARROW, format and standalone. */
    static final int[] STYLES = {1, 2, 4, 0x8001, 0x8002, 0x8004};
    /** CalendarDataUtility.retrieveFieldValueNames styles: those and ALL_STYLES. */
    static final int[] ALL_STYLES = {0, 1, 2, 4, 0x8001, 0x8002, 0x8004};
    /** Calendar fields with names, and their value ranges (the era's is the
     *  calendar's own; the Japanese calendar names its first year). */
    static final int[][] FIELDS = {{Calendar.ERA, 0, 1}, {Calendar.YEAR, 1, 1}, {Calendar.MONTH, 0, 11},
            {Calendar.DAY_OF_WEEK, 1, 7}, {Calendar.AM_PM, 0, 1}};
    static final String[] zoneIds;
    static {
        zoneIds = TimeZone.getAvailableIDs();
        java.util.Arrays.sort(zoneIds);
    }

    /** TimeZone.getDisplayName's name for a zone without one in the locale
     *  data: a custom id as it is, else ZoneInfoFile.toCustomID of the raw
     *  offset (with the DST savings for daylight time). The wasm's ported
     *  TimeZone computes it the same way. */
    static String fallbackZoneName(String id, TimeZone tz, boolean daylight) {
        if (id.startsWith("GMT") && id.length() > 3 && (id.charAt(3) == '+' || id.charAt(3) == '-')) return id;
        int offset = tz.getRawOffset() + (daylight ? tz.getDSTSavings() : 0);
        return customId(offset);
    }

    static String customId(int offsetMillis) {
        int minutes = offsetMillis / 60000;
        char sign = minutes >= 0 ? '+' : '-';
        minutes = Math.abs(minutes);
        return String.format(Locale.ROOT, "GMT%c%02d:%02d", sign, minutes / 60, minutes % 60);
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        String feature = args.length > 1 ? args[1].strip() : "none";
        Files.createDirectories(out.getParent());

        TreeSet<String> languages = new TreeSet<>();
        if (feature.equals("all")) {
            for (Locale l : Locale.getAvailableLocales())
                if (!l.getLanguage().isEmpty()) languages.add(l.getLanguage());
        } else if (!feature.equals("none")) {
            for (String c : feature.split(",")) languages.add(c.strip());
        }
        // The keys: root, each language, each JDK locale of those languages
        // without script or extension, as Locale.toString writes them. The
        // locales the Locale constructor itself gives an extension (ja_JP_JP
        // a Japanese calendar, th_TH_TH Thai digits) are there too, keyed by
        // their language, country and variant: the wasm's Locale has no
        // extensions.
        TreeMap<String, Locale> locales = new TreeMap<>();
        locales.put("", Locale.ROOT);
        for (String lang : languages) locales.put(lang, Locale.of(lang));
        for (Locale l : Locale.getAvailableLocales()) {
            if (!languages.contains(l.getLanguage()) || !l.getScript().isEmpty()) continue;
            if (!l.hasExtensions()) locales.put(l.toString(), l);
            else if (Locale.of(l.getLanguage(), l.getCountry(), l.getVariant()).equals(l))
                locales.put(l.getLanguage() + "_" + l.getCountry() + "_" + l.getVariant(), l);
        }

        Class<?> adapterClass = Class.forName("sun.util.locale.provider.LocaleProviderAdapter");
        Object adapter = adapterClass.getMethod("getResourceBundleBased").invoke(null);
        Method getResources = adapterClass.getMethod("getLocaleResources", Locale.class);
        Class<?> resourcesClass = Class.forName("sun.util.locale.provider.LocaleResources");
        Method dfsData = resourcesClass.getMethod("getDecimalFormatSymbolsData");
        Method numberPatterns = resourcesClass.getMethod("getNumberPatterns");
        Method dateTimePattern = resourcesClass.getMethod("getDateTimePattern", int.class, int.class, Calendar.class);
        Class<?> rbAdapter = Class.forName("sun.util.locale.provider.ResourceBundleBasedAdapter");
        Class<?> cdu = Class.forName("sun.util.locale.provider.CalendarDataUtility");
        Method fieldValueName = cdu.getMethod("retrieveFieldValueName", String.class, int.class, int.class, int.class,
                Locale.class);
        Method fieldValueNames = cdu.getMethod("retrieveFieldValueNames", String.class, int.class, int.class,
                Locale.class);
        Object localeData = rbAdapter.getMethod("getLocaleData").invoke(adapter);
        Method dateFormatData = localeData.getClass().getMethod("getDateFormatData", Locale.class);
        // BreakIteratorProviderImpl's data (package-private methods): the
        // word break iterator of the locale, which String's final sigma
        // rule reads (ConditionalSpecialCasing).
        Object jre = adapterClass.getMethod("forJRE").invoke(null);
        Method breakInfo = resourcesClass.getDeclaredMethod("getBreakIteratorInfo", String.class);
        Method breakResources = resourcesClass.getDeclaredMethod("getBreakIteratorResources", String.class);
        breakInfo.setAccessible(true);
        breakResources.setAccessible(true);
        TreeMap<String, Object[]> binaries = new TreeMap<>();

        // record text -> keys sharing it
        LinkedHashMap<String, List<String>> records = new LinkedHashMap<>();
        // zone name table text -> its number; per language, its zones' lines
        // and the number of its table
        LinkedHashMap<String, String> zoneTables = new LinkedHashMap<>();
        Map<String, Map<String, String>> zoneLines = new java.util.HashMap<>();
        Map<String, String> languageTables = new java.util.HashMap<>();
        // TimeZone.getDisplayName of every zone in every locale, the root
        // locale last: the JDK fills in a name its data lacks in place, in
        // the array of the locale asked, and a locale takes a short name from
        // the root's array, so asking the root first would hand the root's
        // names to the locales after it. A process that asks one locale, as
        // the CLI does, gets the locale's own.
        Map<String, String[][]> zoneNames = new java.util.HashMap<>();
        List<String> zoneOrder = new ArrayList<>(locales.keySet());
        zoneOrder.remove("");
        zoneOrder.add("");
        for (String key : zoneOrder) {
            Locale l = locales.get(key);
            String[][] all = new String[zoneIds.length][];
            for (int zi = 0; zi < zoneIds.length; zi++) {
                TimeZone tz = TimeZone.getTimeZone(zoneIds[zi]);
                all[zi] = new String[] {tz.getDisplayName(false, TimeZone.SHORT, l), tz.getDisplayName(false, TimeZone.LONG, l),
                        tz.getDisplayName(true, TimeZone.SHORT, l), tz.getDisplayName(true, TimeZone.LONG, l)};
            }
            zoneNames.put(key, all);
        }
        for (Map.Entry<String, Locale> e : locales.entrySet()) {
            Locale l = e.getValue();
            Object res = getResources.invoke(adapter, l);
            StringBuilder r = new StringBuilder();
            Object[] dfs = (Object[]) dfsData.invoke(res);
            put(r, "dfs.numberElements", (String[]) dfs[0]);
            put(r, "dfs.intlCurrencySymbol", (String) dfs[1]);
            put(r, "dfs.currencySymbol", (String) dfs[2]);
            put(r, "numberPatterns", (String[]) numberPatterns.invoke(res));
            // The currency DecimalFormatSymbols settles on (code, symbol),
            // computed by the JDK's Currency for the locale's country.
            java.text.DecimalFormatSymbols symbols = java.text.DecimalFormatSymbols.getInstance(l);
            put(r, "dfs.currency", new String[] {symbols.getInternationalCurrencySymbol(),
                    symbols.getCurrencySymbol(), symbols.getCurrency() == null ? null : symbols.getCurrency().getCurrencyCode(),
                    symbols.getCurrency() == null ? null : Integer.toString(symbols.getCurrency().getDefaultFractionDigits())});
            // The locale's own calendar, as DateFormatProviderImpl and
            // SimpleDateFormat take it (buddhist for th_TH).
            Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), l);
            for (int t = -1; t <= 3; t++)
                for (int d = -1; d <= 3; d++)
                    if (t >= 0 || d >= 0)
                        put(r, "dateTimePattern." + t + "." + d, (String) dateTimePattern.invoke(res, t, d, calendar));
            ResourceBundle bundle = (ResourceBundle) dateFormatData.invoke(localeData, l);
            for (String k : DFS_KEYS) {
                if (!bundle.containsKey(k)) continue;
                Object v = bundle.getObject(k);
                if (v instanceof String[] a) put(r, "dfd." + k, a);
                else put(r, "dfd.s." + k, (String) v);
            }
            // CalendarDataUtility's names, for the Gregorian calendar and the
            // locale's own: "cdu.<type>.<field>.<style>" is the first value
            // and the name of each, "cdus..." the map of getDisplayNames.
            java.util.LinkedHashSet<String> types = new java.util.LinkedHashSet<>(
                    List.of("gregory", calendar.getCalendarType()));
            for (String type : types) {
                Calendar typed = new Calendar.Builder().setCalendarType(type).setLocale(l).build();
                for (int[] f : FIELDS) {
                    int min = f[0] == Calendar.ERA ? typed.getMinimum(Calendar.ERA) : f[1];
                    int max = f[0] == Calendar.ERA ? typed.getMaximum(Calendar.ERA) : f[2];
                    for (int style : STYLES) {
                        String[] names = new String[max - min + 2];
                        names[0] = Integer.toString(min);
                        boolean any = false;
                        for (int v = min; v <= max; v++) {
                            names[v - min + 1] = (String) fieldValueName.invoke(null, type, f[0], v, style, l);
                            any |= names[v - min + 1] != null;
                        }
                        if (any) put(r, "cdu." + type + "." + f[0] + "." + style, names);
                    }
                    for (int style : ALL_STYLES) {
                        @SuppressWarnings("unchecked")
                        Map<String, Integer> m = (Map<String, Integer>) fieldValueNames.invoke(null, type, f[0], style, l);
                        if (m == null) continue;
                        String[] entries = new String[m.size() * 2];
                        int i = 0;
                        for (Map.Entry<String, Integer> en : m.entrySet()) {
                            entries[i++] = en.getKey();
                            entries[i++] = Integer.toString(en.getValue());
                        }
                        put(r, "cdus." + type + "." + f[0] + "." + style, entries);
                    }
                }
            }
            // TimeZone.getDisplayName of every zone, in a table shared by the
            // locales that have the same; a name the JDK computes from the
            // zone's offsets (no name in its data) is left out, null, and
            // computed again from those offsets (@regions). A zone is named
            // by its number in "tzids", and a zone with the names of an
            // earlier one in the same table by "@" and that zone's number. A
            // locale with a country keeps only the zones whose names differ
            // from its language's ("zonesbase"); a zone without any name
            // there is a line of nulls.
            TreeMap<String, String> lines = new TreeMap<>();
            for (int zi = 0; zi < zoneIds.length; zi++) {
                String z = zoneIds[zi];
                TimeZone tz = TimeZone.getTimeZone(z);
                String[] names = zoneNames.get(e.getKey())[zi].clone();
                for (int i = 0; i < 4; i++)
                    if (names[i].equals(fallbackZoneName(z, tz, i >= 2))) names[i] = null;
                StringBuilder line = new StringBuilder();
                put(line, Integer.toString(zi), names);
                lines.put(Integer.toString(zi), line.toString());
            }
            String base = e.getKey().isEmpty() || l.getCountry().isEmpty() ? null : l.getLanguage();
            Map<String, String> baseLines = base == null ? null : zoneLines.get(base);
            StringBuilder zones = new StringBuilder();
            // names already written in this table -> the first zone with them
            Map<String, String> written = new java.util.HashMap<>();
            for (Map.Entry<String, String> z : lines.entrySet()) {
                String unnamed = z.getKey() + "=" + NUL + SEP + NUL + SEP + NUL + SEP + NUL + "\n";
                String inBase = baseLines == null ? unnamed : baseLines.get(z.getKey());
                if (z.getValue().equals(inBase)) continue;
                String names = z.getValue().substring(z.getKey().length() + 1);
                String first = written.putIfAbsent(names, z.getKey());
                zones.append(first == null ? z.getValue() : z.getKey() + "=@" + first + "\n");
            }
            String table = zoneTables.computeIfAbsent(zones.toString(), k -> Integer.toString(zoneTables.size()));
            put(r, "zones", table);
            if (base == null) {
                zoneLines.put(e.getKey(), lines);
                languageTables.put(e.getKey(), table);
            } else {
                put(r, "zonesbase", languageTables.get(base));
            }
            Object jreRes = getResources.invoke(jre, l);
            String[] classes = (String[]) breakInfo.invoke(jreRes, "BreakIteratorClasses");
            put(r, "break.classes", classes);
            put(r, "break.WordData", binary(binaries, (String) breakInfo.invoke(jreRes, "WordData"),
                    (byte[]) breakResources.invoke(jreRes, "WordData")));
            if ("DictionaryBasedBreakIterator".equals(classes[0]))
                put(r, "break.WordDictionary", binary(binaries, (String) breakInfo.invoke(jreRes, "WordDictionary"),
                        (byte[]) breakResources.invoke(jreRes, "WordDictionary")));
            put(r, "calendarType", calendar.getCalendarType());
            put(r, "week", new String[] {Integer.toString(calendar.getFirstDayOfWeek()),
                    Integer.toString(calendar.getMinimalDaysInFirstWeek())});
            records.computeIfAbsent(r.toString(), k -> new ArrayList<>()).add(e.getKey());
        }

        for (Map.Entry<String, String> t : zoneTables.entrySet())
            records.computeIfAbsent(t.getKey(), k -> new ArrayList<>()).add("@zones:" + t.getValue());

        // The week data of every region, for a language and country the JDK
        // has no locale for (CalendarDataUtility reads it from the region).
        StringBuilder regions = new StringBuilder();
        for (String cc : new TreeSet<>(java.util.Arrays.asList(Locale.getISOCountries()))) {
            Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.of("", cc));
            put(regions, "week." + cc, new String[] {Integer.toString(c.getFirstDayOfWeek()),
                    Integer.toString(c.getMinimalDaysInFirstWeek())});
        }
        // The explicit metazone DST offsets (TimeZoneNameUtility), which
        // SimpleDateFormat's zone name compares, in milliseconds, to tell
        // daylight time: the conversion is SimpleDateFormat's own, done here
        // since the wasm's class library has no java.time.
        Method explicitDstOffset = Class.forName("sun.util.locale.provider.TimeZoneNameUtility")
                .getMethod("explicitDstOffset", String.class);
        for (String id : new TreeSet<>(java.util.Arrays.asList(TimeZone.getAvailableIDs()))) {
            String offset = (String) explicitDstOffset.invoke(null, id);
            if (offset != null) put(regions, "dstoffset." + id,
                    Integer.toString(java.time.ZoneOffset.of(offset).getTotalSeconds() * 1_000));
        }
        // The zones, in the order of their numbers in the zone tables, and
        // the JDK's time zone rules (ZoneInfoFile reads lib/tzdb.dat).
        put(regions, "tzids", zoneIds);
        Path tzdb = Path.of(System.getProperty("java.home"), "lib", "tzdb.dat");
        put(regions, "tzdb", binary(binaries, "tzdb.dat", Files.readAllBytes(tzdb)));
        // The date of that file, which the wasm's zone code takes for now
        // (JdkLocales.present): the image pins the JDK, so the date is fixed.
        put(regions, "present", Long.toString(Files.getLastModifiedTime(tzdb).toMillis()));
        records.computeIfAbsent(regions.toString(), k -> new ArrayList<>()).add("@regions");

        // The binary data (break iterators, time zone rules), once each.
        for (Map.Entry<String, Object[]> b : binaries.entrySet())
            records.computeIfAbsent("file=" + b.getValue()[0] + "\n", k -> new ArrayList<>()).add("@bin:" + b.getKey());

        // The blob: the distinct records; the index maps every key to one.
        ByteArrayOutputStream blob = new ByteArrayOutputStream();
        TreeMap<String, int[]> index = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : records.entrySet()) {
            byte[] b = e.getKey().getBytes(StandardCharsets.UTF_8);
            int[] span = {blob.size(), b.length};
            blob.writeBytes(b);
            for (String key : e.getValue()) index.put(key, span);
        }
        for (Map.Entry<String, Object[]> b : binaries.entrySet()) {
            byte[] bytes = (byte[]) b.getValue()[1];
            index.put("@data:" + b.getKey(), new int[] {blob.size(), bytes.length});
            blob.writeBytes(bytes);
        }
        byte[] comp = ThemeDataGenerator.brotliCompress(blob.toByteArray());
        Path resBin = out.resolveSibling("JdkLocaleData.res.bin");
        Files.write(resBin, comp);

        List<String> L = new ArrayList<>();
        L.add("// PROVENANCE: GENERATED by build-tools/JdkLocaleDataGenerator.java.");
        L.add("// DO NOT EDIT (regenerated at every build under target/). Category:");
        L.add("// GENERATED embed data (feature.locales).");
        L.add("//");
        L.add("// The JDK's locale data for " + locales.size() + " locales (" + records.size()
                + " distinct records), read by the ported java.text classes.");
        L.add("package " + PKG + ";");
        L.add("");
        L.add("import org.teavm.interop.Address;");
        L.add("import org.teavm.interop.Import;");
        L.add("");
        L.add("public final class JdkLocaleData {");
        L.add("    private JdkLocaleData() {}");
        L.add("");
        StringBuilder keys = new StringBuilder();
        for (String k : index.keySet()) keys.append(keys.length() == 0 ? "" : ",").append('"').append(k).append('"');
        L.add("    /** Locale keys (Locale.toString), sorted. */");
        L.add("    public static final String[] KEYS = {" + keys + "};");
        StringBuilder offs = new StringBuilder(), lens = new StringBuilder();
        for (int[] span : index.values()) {
            offs.append(offs.length() == 0 ? "" : ",").append(span[0]);
            lens.append(lens.length() == 0 ? "" : ",").append(span[1]);
        }
        L.add("    private static final int[] OFFSETS = {" + offs + "};");
        L.add("    private static final int[] LENGTHS = {" + lens + "};");
        L.add("");
        L.add("    private static final int COMP_LEN = " + comp.length + ";");
        L.add("");
        L.add("    @Import(name = \"res_JdkLocaleData\", module = \"bridge\")");
        L.add("    private static native void resOut(int dst, int srcOffset, int len);");
        L.add("");
        L.add("    private static byte[] RAW;");
        L.add("");
        L.add("    private static synchronized byte[] raw() {");
        L.add("        if (RAW == null) {");
        L.add("            byte[] comp = new byte[COMP_LEN];");
        L.add("            resOut(Address.ofData(comp).toInt(), 0, COMP_LEN);");
        L.add("            RAW = org.plantumlwasm.bridge.BrotliBridge.decompress(comp);");
        L.add("        }");
        L.add("        return RAW;");
        L.add("    }");
        L.add("");
        L.add("    /** The bytes of KEYS[i] (a binary resource). */");
        L.add("    public static byte[] bytes(int i) {");
        L.add("        return java.util.Arrays.copyOfRange(raw(), OFFSETS[i], OFFSETS[i] + LENGTHS[i]);");
        L.add("    }");
        L.add("");
        L.add("    /** The record text of KEYS[i]. */");
        L.add("    public static String record(int i) {");
        L.add("        return new String(raw(), OFFSETS[i], LENGTHS[i], java.nio.charset.StandardCharsets.UTF_8);");
        L.add("    }");
        L.add("}");
        L.add("");
        Files.writeString(out, String.join("\n", L));
        System.out.println("wrote " + out + " (" + locales.size() + " locales, " + records.size()
                + " distinct records, " + blob.size() + " bytes -> brotli " + comp.length + ") + "
                + resBin.getFileName());
    }

    /** Registers a binary resource, returns its id (sha-256 prefix). */
    static String binary(TreeMap<String, Object[]> binaries, String file, byte[] data) throws Exception {
        byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(data);
        String id = java.util.HexFormat.of().formatHex(h, 0, 8);
        binaries.putIfAbsent(id, new Object[] {file, data});
        return id;
    }

    static void put(StringBuilder r, String key, String value) {
        r.append(key).append('=').append(value == null ? String.valueOf(NUL) : value).append('\n');
    }

    static void put(StringBuilder r, String key, String[] values) {
        r.append(key).append('=');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) r.append(SEP);
            r.append(values[i] == null ? String.valueOf(NUL) : values[i]);
        }
        r.append('\n');
    }
}
