// PROVENANCE: in-house harness. Category: GLUE (test).
// HARNESS: the locale-sensitive JDK behavior of the wasm against the JDK of
// the reference CLI. The `locales` probe (src/main/java/org/plantumlwasm/
// probe/LocaleProbe.java) runs on the JVM and inside the wasm (a
// `PROBE:locales` source rendered through the Typst host), for every
// language of the CLDR data the build can compile and a set of locales with
// a country. Each (locale, section) pair counts as one case: dates over
// every pattern letter, date styles, date symbols, java.time names, number
// formats, String.format and case mapping must be byte-identical.
// The wasm must be built with feature.locales=all (configs/full.properties).
// Run (container): java tests/LocaleCases.java   -> "[locale-cases] TOTAL : n/m"

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LocaleCases {

    /** Locales with a country or region whose data may differ from their
     *  language's, besides every language of the build. The host passes
     *  language-COUNTRY only (no script): zh-TW reaches zh-Hant through the
     *  JDK's own resolution. The variants ja-JP-JP and th-TH-TH are the ones
     *  the JDK's Locale turns into a Japanese calendar and Thai digits. */
    static final List<String> REGIONAL = List.of(
        "en-US", "en-GB", "en-IN", "en-AU", "fr-CA", "fr-CH", "de-AT", "de-CH", "es-MX", "es-419",
        "pt-BR", "pt-PT", "zh-CN", "zh-TW", "zh-HK", "zh-SG", "sr-RS", "sr-BA", "ar-EG", "ar-SA",
        "nb-NO", "nn-NO", "hi-IN", "bn-IN", "ta-LK", "ms-SG", "it-CH", "nl-BE", "th-TH",
        "ja-JP-JP", "th-TH-TH");

    static final Path WORK = Path.of("target/locale-cases");

    public static void main(String[] args) throws Exception {
        int total = 0, ok = 0;
        // Every compiled class of the ported java.text, sun.text,
        // java.util.Formatter and calendar families has its mapClass line
        // (src/main/resources/META-INF/teavm.properties): TeaVM renames the
        // references inside mapped classes only, so an unmapped class that
        // names a port loads it a second time, under the port's name.
        String props = Files.readString(Path.of("src/main/resources/META-INF/teavm.properties"));
        List<String> unmapped = new ArrayList<>();
        for (String[] family : new String[][] {{"text", "java.text."}, {"suntext", "sun.text."}, {"util", "java.util."}}) {
            Path dir = Path.of("target/classes/org/plantumlwasm/port/" + family[0]);
            if (!Files.isDirectory(dir)) continue;
            try (var st = Files.list(dir)) {
                for (Path c : st.toList()) {
                    String f = c.getFileName().toString();
                    if (!f.endsWith(".class")) continue;
                    String name = f.substring(0, f.length() - 6);
                    String prefix = "mapClass|org.plantumlwasm.port." + family[0] + "." + name + "=";
                    boolean mapped = props.contains(prefix + family[1] + name + "\n");
                    // The classes of sun.util.calendar keep their package,
                    // BuddhistCalendar sun.util's.
                    if (family[0].equals("util")) mapped |= props.contains(prefix + "sun.util.calendar." + name + "\n")
                            || props.contains(prefix + "sun.util." + name + "\n");
                    if (!mapped) unmapped.add(family[0] + "." + name);
                }
            }
        }
        total++;
        if (unmapped.isEmpty()) ok++;
        else System.out.println("[locale-cases] ported classes without a mapClass line: " + unmapped);

        List<String> locales = new ArrayList<>(languages());
        locales.addAll(REGIONAL);
        String input = String.join(",", locales);
        Files.createDirectories(WORK);

        String jvm = runJvm(input);
        String wasm = runWasm(input);
        Files.writeString(WORK.resolve("jvm.txt"), jvm);
        Files.writeString(WORK.resolve("wasm.txt"), wasm);

        Map<String, String> ref = sections(jvm), ours = sections(wasm);
        for (Map.Entry<String, String> e : ref.entrySet()) {
            total++;
            String o = ours.get(e.getKey());
            if (e.getValue().equals(o)) { ok++; continue; }
            String[] a = e.getValue().split("\n", -1), b = o == null ? new String[0] : o.split("\n", -1);
            int i = 0;
            while (i < a.length && i < b.length && a[i].equals(b[i])) i++;
            System.out.println("[locale-cases] " + e.getKey() + " DIFFERS\n  jvm : "
                    + (i < a.length ? a[i] : "<absent>") + "\n  wasm: " + (i < b.length ? b[i] : "<absent>"));
        }
        System.out.println("[locale-cases] " + locales.size() + " locales, whole outputs in " + WORK);
        System.out.println("[locale-cases] TOTAL : " + ok + "/" + total);
        if (ok != total) System.exit(1);
    }

    /** The languages feature.locales=all compiles, as Build.java resolves them. */
    static List<String> languages() throws Exception {
        String out = new String(ApiByteCases.exec(List.of("java", "build-tools/Build.java", "--list", "locales"), null, null),
                StandardCharsets.UTF_8);
        List<String> langs = new ArrayList<>();
        boolean in = false;
        for (String line : out.split("\n")) {
            if (line.startsWith("feature.locales")) { in = true; continue; }
            if (!in) continue;
            String t = line.strip();
            if (t.isEmpty()) break;
            String code = t.split("\\s+")[0];
            if (!code.equals("name")) langs.add(code);
        }
        if (langs.isEmpty()) throw new IllegalStateException("no language from Build.java --list locales:\n" + out);
        return langs;
    }

    /** "## tag" / "# section" blocks -> "tag section" -> lines. */
    static Map<String, String> sections(String out) {
        Map<String, String> m = new LinkedHashMap<>();
        String tag = "", key = null;
        StringBuilder sb = new StringBuilder();
        for (String line : out.split("\n", -1)) {
            if (line.startsWith("## ")) { tag = line.substring(3); continue; }
            if (line.startsWith("# ")) {
                if (key != null) m.put(key, sb.toString());
                key = tag + " " + line.substring(2);
                sb.setLength(0);
                continue;
            }
            sb.append(line).append('\n');
        }
        if (key != null) m.put(key, sb.toString());
        return m;
    }

    static String runJvm(String input) throws Exception {
        Path classes = WORK.resolve("classes");
        Files.createDirectories(classes);
        List<String> javac = new ArrayList<>(List.of("javac", "-d", classes.toString(),
                "src/main/java/org/plantumlwasm/probe/LocaleProbe.java"));
        ApiByteCases.exec(javac, null, null);
        Path runner = WORK.resolve("Run.java");
        Files.writeString(runner, "public class Run { public static void main(String[] a) {"
                + " System.out.print(org.plantumlwasm.probe.LocaleProbe.run(a[0])); } }\n");
        ApiByteCases.exec(List.of("javac", "-cp", classes.toString(), "-d", classes.toString(), runner.toString()), null, null);
        return new String(ApiByteCases.exec(List.of("java", "-cp", classes.toString(), "Run", input), null, null),
                StandardCharsets.UTF_8);
    }

    static String runWasm(String input) throws Exception {
        Path typ = WORK.resolve("probe.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#metadata(array(render-puml(\"PROBE:locales\\n" + input + "\")))"
                + " <bytes>\n");
        byte[] json = ApiByteCases.exec(List.of("typst", "eval", "--root", ApiByteCases.ROOT.toString(),
                "--input", ApiByteCases.WASM_INPUT, "--in", typ.toString(), ApiByteCases.values("<bytes>")), null, null);
        return new String(ApiByteCases.decodeJsonBytes(json), StandardCharsets.UTF_8);
    }
}
