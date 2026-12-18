// PROVENANCE: in-house tool. Category: HARNESS. Source-launch: `java
// tests/MeasureAll.java [--junit-xml <file>]`. Calls GenOurs + Compare IN
// PROCESS (multi-file source resolution, JEP 458) and ApiByteCases as a
// subprocess (standalone harness).
//
// Consolidated byte-identity measurement vs the upstream CLI over ALL diagram
// families, with the current wasm (assumes a configs/full.properties build +
// postprocess already done -> dist/full/plantuml.wasm up to date). IMAGES=1 is
// forced so <img:> entries receive the assets map (else wrongly counted STRUCT).
// gantt (O(N³)): widened per-entry timeout. Results -> /tmp/measure_all.txt +
// stdout. --junit-xml option: JUnit-style report (CI green/red, one family per
// testcase; failure if not byte-identical), no JUnit/Surefire dependency.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class MeasureAll {

    // Fast families first, gantt last (slow). The last 5 (creole, link,
    // skinparam, style, unicode) are CROSS-CUTTING (markup, not types).
    // See docs/coverage.md.
    static final String[] TYPES = {
        "state-diagram", "object-diagram", "use-case-diagram", "er-diagram", "ebnf", "regex",
        "chart-diagram", "timing-diagram", "emoji_smoke", "yaml", "json", "mindmap-diagram", "wbs-diagram",
        "nwdiag", "salt", "archimate-diagram", "activity-diagram-legacy", "component-diagram",
        "deployment-diagram", "class-diagram", "sequence-diagram", "activity-diagram-beta", "gantt-diagram",
        "creole", "link", "skinparam", "style", "unicode",
        // SVG sprites (SAX parser v6): multi-stop linear gradients
        // (HColorLinearGradient), spreadMethod, radial, stop-opacity.
        "svg-sprite",
        // embedded fonts: pins EVERY face of the 13 TTFs (Sans/Mono/Serif
        // ×4 + Noto Emoji) in SVG (advances: tells real bolds apart); the
        // OBLIQUES are only distinguished in PNG (glyph rasterization):
        // committed png refs, measured via Compare --format=png (auto raster
        // gallery). If a face were missing, the fallback would be SILENT:
        // this family turns the gap into a visible divergence.
        "fonts"
    };

    record Row(String name, int ident, int total) {}

    public static void main(String[] args) throws Exception {
        Path junitXml = null;
        for (int i = 0; i < args.length; i++)
            if (args[i].equals("--junit-xml") && i + 1 < args.length) junitXml = Path.of(args[++i]);

        Path res = Path.of("/tmp/measure_all.txt");
        List<String> resLines = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        int totId = 0, totN = 0;

        // Render ALL families through ONE shared batch queue (the 28
        // sequential pools each paid their own tail: ~2x slower).
        GenOurs.renderMany(List.of(TYPES), "svg", true,
                t -> t.equals("gantt-diagram") ? 300 : 60);      // IMAGES=1
        for (String t : TYPES) {
            if (!Files.isDirectory(Path.of("tests/corpus", t))) continue;
            Compare.Stats st = Compare.compare(t, "svg");
            double rate = st.total > 0 ? 100.0 * st.ident / st.total : 0;
            String line = t + " : byte identity rate: " + st.ident + "/" + st.total
                    + String.format(" = %.1f%%", rate);
            System.out.println(line);
            resLines.add(line);
            rows.add(new Row(t, st.ident, st.total));
            totId += st.ident; totN += st.total;
        }
        String corpusLine = "corpus : " + totId + "/" + totN + " = " + pct(totId, totN) + "%";
        System.out.println(corpusLine); resLines.add(corpusLine);

        // Families marked .no-byte (tests/corpus/<f>/.no-byte): ENVIRONMENT
        // diagrams (version, listfonts, stdlib...) whose wasm output DIFFERS
        // from the CLI by nature. Rendered for the gallery (ENV status),
        // never counted in byte identity, no refs.
        try (var s = Files.newDirectoryStream(Path.of("tests/corpus"))) {
            for (Path fam : s) {
                if (!Files.isRegularFile(fam.resolve(".no-byte"))) continue;
                String t = fam.getFileName().toString();
                GenOurs.Result r = GenOurs.render(t, "svg", true, 60);
                java.util.Set<String> env = Compare.envExcludes(t);
                if (env.isEmpty()) {
                    // Fully out-of-scope family (historical behavior).
                    String line = t + " : " + r.ok + "/" + r.n
                            + " rendered (outside the byte scope: env)";
                    System.out.println(line); resLines.add(line);
                } else {
                    // PARTIAL scope: entries outside `exclude:` are counted
                    // in byte identity (e.g. listfonts, deterministic since
                    // the font-universe alignment).
                    Compare.Stats st = Compare.compare(t, "svg");
                    String line = t + " : byte identity rate: " + st.ident + "/" + st.total
                            + String.format(" = %.1f%%", st.total > 0 ? 100.0 * st.ident / st.total : 0)
                            + " (+" + env.size() + " ENV out of scope)";
                    System.out.println(line); resLines.add(line);
                    rows.add(new Row(t, st.ident, st.total));
                    totId += st.ident; totN += st.total;
                }
            }
        }

        // API cases (locale/themes/includes/random-seeds/fonts + niches): byte
        // identity vs the CLI, covers what the corpus does not exercise.
        // Standalone harness.
        // A case file that gives no total (it did not compile or crashed)
        // fails the run: its cases would otherwise drop out of the total.
        List<String> broken = new ArrayList<>();
        int[] api = runApiCases();
        String apiLine = "api-cases : " + (api != null ? api[0] + "/" + api[1] : "FAILED");
        System.out.println(apiLine); resLines.add(apiLine);
        if (api == null) broken.add("api-cases");
        if (api != null) { rows.add(new Row("api-cases", api[0], api[1])); totId += api[0]; totN += api[1]; }

        // CLI argv cases (render-puml `cli:` arg: formats/-S/-P/-D/--theme/
        // -filename/-darkmode/-nometadata/-pipeimageindex...): byte identity
        // vs the CLI at the SAME argv. Standalone harness (tests/CliArgsCases.java).
        int[] cliArgs = runSubHarness("tests/CliArgsCases.java", "cli-args");
        String cliLine = "cli-args : " + (cliArgs != null ? cliArgs[0] + "/" + cliArgs[1] : "FAILED");
        System.out.println(cliLine); resLines.add(cliLine);
        if (cliArgs == null) broken.add("cli-args");
        if (cliArgs != null) { rows.add(new Row("cli-args", cliArgs[0], cliArgs[1])); totId += cliArgs[0]; totN += cliArgs[1]; }

        // wasmi stack campaign: byte parity at the pinned SAFE DEPTHS (a
        // regression of an anti-recursion shadow becomes visible).
        // Standalone harness (tests/StackStressCases.java, --pin mode).
        int[] stack = runSubHarness("tests/StackStressCases.java", "stack-stress", "--pin");
        String stackLine = "stack-stress : " + (stack != null ? stack[0] + "/" + stack[1] : "FAILED");
        System.out.println(stackLine); resLines.add(stackLine);
        if (stack == null) broken.add("stack-stress");
        if (stack != null) { rows.add(new Row("stack-stress", stack[0], stack[1])); totId += stack[0]; totN += stack[1]; }

        // License machinery of the build configurations (report verdicts, configs
        // configs, effect of the license keys). Standalone harness
        // (tests/LicenseCases.java).
        // Locale-sensitive JDK behavior against the JVM of the CLI, every
        // language of the build (tests/LocaleCases.java).
        int[] loc = runSubHarness("tests/LocaleCases.java", "locale-cases");
        String locLine = "locale-cases : " + (loc != null ? loc[0] + "/" + loc[1] : "FAILED");
        System.out.println(locLine); resLines.add(locLine);
        if (loc == null) broken.add("locale-cases");
        if (loc != null) { rows.add(new Row("locale-cases", loc[0], loc[1])); totId += loc[0]; totN += loc[1]; }

        int[] lic = runSubHarness("tests/LicenseCases.java", "license-cases");
        String licLine = "license-cases : " + (lic != null ? lic[0] + "/" + lic[1] : "FAILED");
        System.out.println(licLine); resLines.add(licLine);
        if (lic == null) broken.add("license-cases");
        if (lic != null) { rows.add(new Row("license-cases", lic[0], lic[1])); totId += lic[0]; totN += lic[1]; }

        String totalLine = "TOTAL : " + totId + "/" + totN + " = " + pct(totId, totN) + "%";
        System.out.println(totalLine); resLines.add(totalLine);

        Files.write(res, String.join("\n", resLines).concat("\n").getBytes(StandardCharsets.UTF_8));
        if (junitXml != null) { writeJunit(junitXml, rows); System.out.println("[measure_all] JUnit report -> " + junitXml); }
        if (!broken.isEmpty()) {
            System.err.println("[measure_all] no total from: " + String.join(", ", broken));
            System.exit(1);
        }
    }

    /** Runs ApiByteCases (subprocess) and extracts "[api-cases] TOTAL : n/n". */
    static int[] runApiCases() throws IOException, InterruptedException {
        return runSubHarness("tests/ApiByteCases.java", "api-cases");
    }

    /** Runs a standalone harness (subprocess) and extracts "[tag] TOTAL : n/n". */
    static int[] runSubHarness(String mainFile, String tag, String... extraArgs) throws IOException, InterruptedException {
        // Same JVM as the current process (java.home), not whatever `java` is
        // on PATH: on a host with several JDKs the sub-harness could silently
        // run under a different one than the rest of the measurement.
        java.nio.file.Path javaBin = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java");
        var cmd = new java.util.ArrayList<>(java.util.List.of(
                Files.exists(javaBin) ? javaBin.toString() : "java", mainFile));
        cmd.addAll(java.util.List.of(extraArgs));
        Process p = new ProcessBuilder(cmd)
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        var m = java.util.regex.Pattern.compile("\\[" + tag + "\\] TOTAL : (\\d+)/(\\d+)").matcher(out);
        if (m.find()) return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        // Failure: the last 20 lines here, the whole output in a file. The
        // cases of a harness run in parallel, so the error that stopped it
        // can be followed by the output of the cases still running.
        String[] lines = out.split("\n");
        for (int i = Math.max(0, lines.length - 20); i < lines.length; i++) System.out.println(lines[i]);
        Path log = Path.of("target", tag + ".log");
        Files.createDirectories(log.getParent());
        Files.writeString(log, out);
        System.out.println("[measure_all] " + tag + ": whole output in " + log);
        return null;
    }

    static String pct(int id, int n) {
        return n > 0 ? String.format("%.1f", 100.0 * id / n) : "0";
    }

    /** JUnit-style report: one family = one testcase, failure if ident < total. */
    static void writeJunit(Path path, List<Row> rows) throws IOException {
        int failures = 0;
        for (Row r : rows) if (r.ident < r.total) failures++;
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        x.append("<testsuite name=\"measure_all\" tests=\"").append(rows.size())
         .append("\" failures=\"").append(failures).append("\">\n");
        for (Row r : rows) {
            x.append("  <testcase classname=\"byte-identity\" name=\"").append(xml(r.name))
             .append("\" identical=\"").append(r.ident).append("\" total=\"").append(r.total).append("\">");
            if (r.ident < r.total)
                x.append("\n    <failure message=\"").append(r.ident).append('/').append(r.total)
                 .append(" byte-identical\">").append(r.total - r.ident)
                 .append(" non byte-identical entry(ies)</failure>\n  ");
            x.append("</testcase>\n");
        }
        x.append("</testsuite>\n");
        Files.writeString(path, x.toString());
    }

    static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
