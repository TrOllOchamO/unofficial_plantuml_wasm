// PROVENANCE: in-house tool.
// Category: HARNESS. Source-launch: `java tests/Compare.java [type] [--format=fmt]
// [-v]`. Reused in process by tests/MeasureAll.java (compare() method).
//
// Compares OUR outputs (tests/ours) to the CLI refs (tests/refs) and categorizes:
//   IDENTICAL      : identical bytes.
//   DIMS_DIFFER    : same tag sequence (structure), numbers/content differ.
//   STRUCT_DIFFER  : different tag sequence (uncovered feature).
//   CONTENT_DIFFER : text format (atxt/utxt) not identical (no SVG structure).
//   NO_OURS        : no output on the wasm side (trap / failure). NO_REF : no CLI ref.
// Output: recap per cause (+ example) and byte identity rate.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Compare {

    static final Pattern NUM = Pattern.compile("-?\\d+\\.?\\d*");
    static final Pattern TAG = Pattern.compile("<\\s*(/?[A-Za-z?][\\w:-]*)");

    /** Consolidated result of one corpus. */
    public static final class Stats {
        public int ident, total;
        public final Map<String, Integer> cats = new LinkedHashMap<>();
        public final Map<String, String> examples = new LinkedHashMap<>();
        public final List<String[]> rows = new ArrayList<>();  // {name, cat, why}
    }

    public static void main(String[] args) throws Exception {
        List<String> pos = new ArrayList<>();
        String format = "svg";
        boolean verbose = false;
        for (String a : args) {
            if (a.startsWith("--format=")) format = a.substring("--format=".length());
            else if (a.equals("-v")) verbose = true;
            else if (!a.startsWith("-")) pos.add(a);
        }
        String type = pos.isEmpty() ? "sequence-diagram" : pos.get(0);
        Stats st = compare(type, format);

        if (verbose)
            for (String[] row : st.rows)
                if (!row[1].equals("IDENTICAL"))
                    System.out.printf("  %-14s %s  %s%n", row[1], row[0], row[2]);

        System.out.println("\n=== RECAP corpus " + type + " (format " + format + ") ===");
        for (String cat : new String[]{"IDENTICAL", "DIMS_DIFFER", "CONTENT_DIFFER", "STRUCT_DIFFER", "NO_OURS", "NO_REF"})
            if (st.cats.containsKey(cat))
                System.out.printf("  %-14s %3d   ex: %s%n", cat, st.cats.get(cat), st.examples.get(cat));
        double rate = st.total > 0 ? 100.0 * st.ident / st.total : 0;
        System.out.printf("%nByte identity rate: %d/%d = %.1f%%%n", st.ident, st.total, rate);
    }

    /** ENV entries of a PARTIAL-scope family: `exclude: <name>` lines of the
     *  tests/corpus/<type>/.no-byte marker. A .no-byte family WITHOUT exclude
     *  lines stays fully out of scope (historical behavior, cf.
     *  GenGallery.envStats); WITH exclusions, only the listed entries are ENV
     *  (rendered + CLI model in the gallery, never counted), the rest is
     *  counted as normal byte identity (e.g. env-info: version=ENV,
     *  listfonts=IN SCOPE since the font-universe alignment). */
    public static java.util.Set<String> envExcludes(String type) throws IOException {
        Path marker = Path.of("tests/corpus", type, ".no-byte");
        java.util.Set<String> out = new java.util.TreeSet<>();
        if (!Files.isRegularFile(marker)) return out;
        for (String line : Files.readAllLines(marker))
            if (line.trim().startsWith("exclude: "))
                out.add(line.trim().substring("exclude: ".length()).trim());
        return out;
    }

    /** Compares the <type> corpus at the given format. */
    public static Stats compare(String type, String format) throws IOException {
        boolean svg = "svg".equals(format);
        String ext = format;
        Path ours = svg ? Path.of("tests/ours", type) : Path.of("tests/ours", type, format);
        Path refs = svg ? Path.of("tests/refs", type) : Path.of("tests/refs", type, format);

        Stats st = new Stats();
        if (!Files.isDirectory(refs)) return st;  // no refs -> total 0

        // Names = ref basenames (.ext), sorted.
        TreeSet<String> names = new TreeSet<>();
        try (var s = Files.newDirectoryStream(refs, "*." + ext)) {
            for (Path p : s) {
                String n = p.getFileName().toString();
                names.add(n.substring(0, n.length() - ext.length() - 1));
            }
        }
        java.util.Set<String> env = envExcludes(type);
        for (String nm : names) {
            if (env.contains(nm)) {
                // ENV: out of scope per entry (never counted), but listed
                // for the gallery (wasm render + CLI model side by side).
                st.rows.add(new String[]{nm, "ENV", ""});
                continue;
            }
            String[] cw = classify(nm, ours, refs, ext, svg);
            st.cats.merge(cw[0], 1, Integer::sum);
            st.examples.putIfAbsent(cw[0], nm);
            st.rows.add(new String[]{nm, cw[0], cw[1] == null ? "" : cw[1]});
        }
        st.total = names.size() - env.size();
        st.ident = st.cats.getOrDefault("IDENTICAL", 0);
        return st;
    }

    /** {category, reason}. */
    static String[] classify(String name, Path oursDir, Path refsDir, String ext, boolean svg) throws IOException {
        Path fo = oursDir.resolve(name + "." + ext);
        Path fr = refsDir.resolve(name + "." + ext);
        boolean hasO = Files.exists(fo) && Files.size(fo) > 0;
        boolean hasR = Files.exists(fr) && Files.size(fr) > 0;
        if (!hasR) return new String[]{"NO_REF", null};
        if (!hasO) return new String[]{"NO_OURS", null};
        byte[] bo = Files.readAllBytes(fo), br = Files.readAllBytes(fr);
        if (java.util.Arrays.equals(bo, br)) return new String[]{"IDENTICAL", null};
        // Text (atxt/utxt): no SVG structure -> pure byte comparison.
        if (!svg) return new String[]{"CONTENT_DIFFER", "text bytes differ"};
        String to = new String(bo, StandardCharsets.UTF_8), tr = new String(br, StandardCharsets.UTF_8);
        if (structure(to).equals(structure(tr))) {
            if (numbersBlanked(to).equals(numbersBlanked(tr)))
                return new String[]{"DIMS_DIFFER", "same structure+text, numbers differ"};
            return new String[]{"DIMS_DIFFER", "same tag sequence, content/numbers differ"};
        }
        return new String[]{"STRUCT_DIFFER", "different tag sequence"};
    }

    /** Skeleton: sequence of tag names. */
    static List<String> structure(String text) {
        List<String> tags = new ArrayList<>();
        Matcher m = TAG.matcher(text);
        while (m.find()) tags.add(m.group(1));
        return tags;
    }

    /** Text with every number replaced by '#'. */
    static String numbersBlanked(String text) {
        return NUM.matcher(text).replaceAll("#");
    }
}
