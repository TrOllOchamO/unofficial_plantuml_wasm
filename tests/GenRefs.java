// PROVENANCE: in-house tool. Category:
// HARNESS (dev-time). Source-launch: `GRAPHVIZ_DOT=/…/dot java tests/GenRefs.java
// [type]`. Regenerates the REFERENCE SVGs (and other formats) via the PRISTINE
// PlantUML JAR, with the SAME pins as the wasm (date/locale/fontconfig DejaVu +
// clock/random ASM overlays). The refs are not committed: `make refs-all`
// generates them once after a clone.
//
// Pins (byte parity with the wasm):
//   - TZ=UTC; date tests/.test_date (-Dplantuml.now); locale tests/.test_locale
//     (-Duser.language/-Duser.country); SEEDS seeds (-Dplantuml.tim.random.seeds);
//   - fontconfig DejaVu (FONTCONFIG_FILE + materialized -Dsun.awt.fontconfig);
//   - PlantumlFontWrapper registers the 4 DejaVu Sans + 4 Mono faces (the JDK
//     uses the REAL faces, does not synthesize bold);
//   - cli-overlay overlays: PatchClockCalls/PatchRandomCalls rewrite the jar's
//     classes (clock/random -> ClockSource/SeedSource) -> same contract as the
//     wasm jar's --in-place patch. DISJOINT overlays (37 clock ∩ 6 random = ∅).
//   - Graphviz dot 14.1.5 PINNED via GRAPHVIZ_DOT env (read natively by PlantUML);
//     the system dot diverges -> explicitly REQUIRED (no silent fallback).
// Output: tests/refs/<type>[/<format>]/<name>.<ext>. FORCE=1 regenerates all.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;

public final class GenRefs {

    static final String ASM_VER = "9.8";
    static Path HOME = Path.of(System.getProperty("user.home"));
    static Path M2 = HOME.resolve(".m2/repository");
    static Path JAR = M2.resolve("net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar");
    static final String PLANTUML_SHA256 = "e620ae095a2ba0134d3c33fd5ae34ff01e785f3df1796c0898802b8761a033a8";
    static Path CLI_OVERLAY = Path.of("build-tools/cli-overlay").toAbsolutePath();
    static Path WRAPPER_DIR = Path.of("build-tools/wrapper-classes");
    static String JAVA = javaBin("java"), JAVAC = javaBin("javac");

    /** cli-overlay holds patched copies of the jar's classes and the wrapper
     *  is compiled against it; their staleness checks only compare file
     *  dates, so after a jar change (PlantUML version) they would keep
     *  shadowing the new jar. Both are keyed on the jar's sha256. */
    static void dropIfOtherJar() throws IOException {
        Path key = CLI_OVERLAY.resolve(".jar-sha256");
        if (Files.exists(key) && Files.readString(key).trim().equals(PLANTUML_SHA256)) return;
        for (Path dir : List.of(CLI_OVERLAY, WRAPPER_DIR)) {
            if (!Files.exists(dir)) continue;
            try (var w = Files.walk(dir)) {
                for (Path f : w.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        }
        Files.createDirectories(CLI_OVERLAY);
        Files.writeString(key, PLANTUML_SHA256 + "\n");
    }

    public static void main(String[] args) throws Exception {
        if (!Files.exists(Path.of("pom.xml"))) fail("run from the project root", 2);
        List<String> a = new ArrayList<>(List.of(args));
        // --prep-only: prepare ONLY the CLI machinery (jar + overlays + wrapper +
        // fontconfig) then stop, WITHOUT the GRAPHVIZ_DOT guard or the render loop.
        // Used by ApiByteCases (its cases are sequence, no `dot` needed).
        boolean prepOnly = a.remove("--prep-only");
        fetchPristineJar(JAR);   // fetch if absent (sha256 checked); needed by the wrapper
        dropIfOtherJar();
        // --matrix: every family/format of tests/refs.matrix in this one
        // process (the setup is done once; a ref already fresh costs a stat).
        if (a.remove("--matrix")) {
            for (String line : Files.readAllLines(Path.of("tests/refs.matrix"))) {
                if (line.startsWith("#") || !line.contains("=")) continue;
                String fam = line.substring(0, line.indexOf('=')).strip();
                for (String fmt : line.substring(line.indexOf('=') + 1).split(","))
                    if (!fmt.isBlank()) generate(fam, fmt.strip(), false);
            }
            return;
        }
        generate(a.isEmpty() ? "sequence-diagram" : a.get(0), System.getenv().getOrDefault("FORMAT", "svg"), prepOnly);
    }

    static void generate(String type, String format, boolean prepOnly) throws Exception {
        String[] fe = formatFlag(format);       // {cliFlag, ext}
        String cliFlag = fe[0], ext = fe[1];
        Path corpus = Path.of("tests/corpus", type);
        if (!Files.isDirectory(corpus)) fail("corpus not found: " + corpus, 1);
        // .no-byte family (environment diagrams): refs are still generated, as a
        // visual CLI MODEL (side by side in the gallery, ENV status), never
        // counted in byte identity (MeasureAll excludes them). They show what
        // the JVM CLI reports, to check our wasm render does not omit relevant
        // information.
        if (Files.isRegularFile(corpus.resolve(".no-byte")))
            System.out.println("[gen_refs] family " + type + " marked .no-byte: refs = visual CLI"
                    + " model only (outside the byte scope)");
        Path outDir = "svg".equals(format) ? Path.of("tests/refs", type) : Path.of("tests/refs", type, format);
        Files.createDirectories(outDir);

        String asmCp = asmClasspath();

        // --- clock/random ASM overlays (cli-overlay) ---
        compileIfStale(Path.of("src/main/java/org/plantumlwasm/runtime/ClockSource.java"),
                CLI_OVERLAY.resolve("org/plantumlwasm/runtime/ClockSource.class"), null, CLI_OVERLAY);
        compileIfStale(Path.of("src/main/java/org/plantumlwasm/runtime/SeedSource.java"),
                CLI_OVERLAY.resolve("org/plantumlwasm/runtime/SeedSource.class"), null, CLI_OVERLAY);
        // Our in-house UPixel PDF driver: compiled into cli-overlay so the
        // patched UGraphicPdf (pdf-pixel-driver) finds it on the CLI side.
        compileIfStale(Path.of("src/main/java/org/plantumlwasm/pdf/DriverPixelPdf.java"),
                CLI_OVERLAY.resolve("org/plantumlwasm/pdf/DriverPixelPdf.class"), JAR.toString(), CLI_OVERLAY);
        if (!asmCp.isEmpty()) {
            applyOverlay("PatchClockCalls", "clock", asmCp);
            applyOverlay("PatchRandomCalls", "random", asmCp);
            applyOverlay("PatchFlowOrder", "floworder", asmCp);
            applyOverlay("PatchPdfPixelDriver", "pdfpixel", asmCp);   // UGraphicPdf: UPixel registry
            applyPdfOverlay(asmCp);   // COMPOSES on PdfEncryption (random) -> AFTER random
            // PIN-PARITY GUARD: every patcher applied here (CLI side) must
            // also be applied to the wasm jar by StripPlantumlDriver,
            // otherwise the two sides silently drift apart and byte parity
            // breaks with no visible cause. Textual check on the driver
            // source (the single point of truth of the wasm-side list).
            String stripSrc = Files.readString(Path.of("build-tools/StripPlantumlDriver.java"));
            for (String p : new String[]{"PatchClockCalls", "PatchRandomCalls",
                    "PatchFlowOrder", "PatchPdfPixelDriver", "PatchPdfDeterminism"})
                if (!stripSrc.contains("\"" + p + "\""))
                    fail("pin-parity: " + p + " is applied to the reference CLI (GenRefs) but no "
                            + "longer appears in build-tools/StripPlantumlDriver.java (wasm side)", 1);
        } else {
            System.err.println("[gen_refs] ASM absent from ~/.m2 -> clock/random overlays SKIPPED "
                    + "(ok if the corpus uses neither %now/%date nor %random).");
        }

        // --- wrapper (font registration + clock) ---
        Path wrapperClass = WRAPPER_DIR.resolve("PlantumlFontWrapper.class");
        Path clockClass = CLI_OVERLAY.resolve("org/plantumlwasm/runtime/ClockSource.class");
        if (newer(Path.of("build-tools/PlantumlFontWrapper.java"), wrapperClass) || newer(clockClass, wrapperClass)) {
            System.out.println("[gen_refs] compile PlantumlFontWrapper.java");
            Files.createDirectories(WRAPPER_DIR);
            run(List.of(JAVAC, "-cp", CLI_OVERLAY + ":" + JAR, "-d", WRAPPER_DIR.toString(),
                    "build-tools/PlantumlFontWrapper.java"), null, null, null);
        }
        // GraphML: no CLI flag -> API via GraphmlRefHarness (same clock classpath).
        Path graphmlClass = WRAPPER_DIR.resolve("GraphmlRefHarness.class");
        if (format.equals("graphml") && newer(Path.of("build-tools/GraphmlRefHarness.java"), graphmlClass)) {
            System.out.println("[gen_refs] compile GraphmlRefHarness.java");
            Files.createDirectories(WRAPPER_DIR);
            run(List.of(JAVAC, "-cp", CLI_OVERLAY + ":" + JAR, "-d", WRAPPER_DIR.toString(),
                    "build-tools/GraphmlRefHarness.java"), null, null, null);
        }

        // --- pinned DejaVu fontconfig ---
        String fontPath = Path.of("tests/fonts").toAbsolutePath().toString();
        Path fontconfigFile = Path.of("tests/fonts.conf").toAbsolutePath();
        if (!Files.exists(fontconfigFile)) fail(fontconfigFile + " missing", 1);
        Path jdkFontconfig = Path.of(".cache/build/jdk-fontconfig.materialized.properties");
        Files.createDirectories(jdkFontconfig.getParent());
        Files.writeString(jdkFontconfig,
                Files.readString(Path.of("tests/jdk-fontconfig.properties")).replace("@FONTPATH@", fontPath));

        if (prepOnly) {
            System.out.println("[gen_refs] --prep-only: CLI machinery ready (jar + overlays + wrapper + fontconfig)");
            return;
        }

        // --- date / locale pins ---
        String testDate = readTrim(Path.of("tests/.test_date"), "");
        String testLocale = readTrim(Path.of("tests/.test_locale"), "en-US");
        String lLang = testLocale.split("[-_]", 2)[0];
        String lCountry = "";
        if (!testLocale.equals(lLang)) {
            String rest = testLocale.substring(lLang.length() + 1);
            lCountry = rest.split("[-_]", 2)[0];
        }
        String seeds = System.getenv().getOrDefault("SEEDS", "");
        // Persist the effective seeds as a PIN FILE: SEEDS comes from the
        // environment, so the mtime-based upToDate() could not see it change
        // and silently kept stale refs. Written only when the value differs
        // (an unchanged pin must not invalidate anything).
        Path seedsPin = Path.of("target/.genrefs-seeds.pin");
        Files.createDirectories(seedsPin.getParent());
        if (!Files.exists(seedsPin) || !seeds.equals(Files.readString(seedsPin)))
            Files.writeString(seedsPin, seeds);

        // --- PINNED Graphviz dot (env, read natively by PlantUML) ---
        String graphvizDot = System.getenv("GRAPHVIZ_DOT");
        // Default: the dot 14.1.5 built from the vendored source
        // (third-party/graphviz/build-native.sh, see make refs), the same
        // source as the embedded emcc module, hence same layout coordinates.
        Path nativeDot = Path.of("third-party/graphviz/native-bin/dot");
        if ((graphvizDot == null || graphvizDot.isEmpty()) && Files.isExecutable(nativeDot)) {
            graphvizDot = nativeDot.toAbsolutePath().toString();
        }
        if (graphvizDot == null || graphvizDot.isEmpty()) {
            System.err.println("error: GRAPHVIZ_DOT not set. Regenerating svek refs requires a");
            System.err.println("  PINNED Graphviz 14.1.5 (the system dot diverges). E.g.:");
            System.err.println("      GRAPHVIZ_DOT=/path/to/graphviz-14.1.5/dot java tests/GenRefs.java <type>");
            System.err.println("  (The refs are already committed; only regenerate deliberately.)");
            System.exit(2);
        }
        System.out.println("[gen_refs] GRAPHVIZ_DOT=" + graphvizDot);
        final String graphvizDotEnv = graphvizDot;
        inputsPin(Path.of(graphvizDot));

        // --font args: 4 DejaVu Sans + 4 Mono faces.
        List<String> fontArgs = new ArrayList<>();
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            fontArgs.add("--font"); fontArgs.add(fontPath + "/" + f);
        }

        // cli-overlay FIRST: its rewritten .class files take precedence over the JAR.
        String wrapperCp = CLI_OVERLAY + ":" + WRAPPER_DIR + ":" + JAR;
        boolean force = "1".equals(System.getenv().getOrDefault("FORCE", "0"));
        List<Path> pumls = new ArrayList<>();
        try (var s = Files.newDirectoryStream(corpus, "*.puml")) { s.forEach(pumls::add); }
        pumls.sort(java.util.Comparator.comparing(Path::toString));

        // env shared by the CLIs: TZ=UTC + fontconfig; GRAPHVIZ_DOT/PATH inherited.
        var env = new java.util.LinkedHashMap<String, String>();
        env.put("TZ", "UTC");
        env.put("FONTCONFIG_FILE", fontconfigFile.toString());
        env.put("GRAPHVIZ_DOT", graphvizDotEnv);

        int n = 0, ok = 0, failCount = 0;
        for (Path puml : pumls) {
            String name = puml.getFileName().toString();
            name = name.substring(0, name.length() - ".puml".length());
            Path out = outDir.resolve(name + "." + ext);
            // REMOTE <img:URL> case in PDF: the render embeds the image FETCHED
            // from the network (so not reproducible: online=web image,
            // offline=nothing, wasm=embedded fallback). No committed ref. An
            // image PROVIDED as a resource does work (cf ApiByteCases.caseImgJpegPdf).
            if (format.equals("pdf") && Files.readString(puml).contains("<img:http")) {
                Files.deleteIfExists(out);
                continue;
            }
            n++;
            // Where the CLI writes nothing (its own crash or refusal), a marker
            // remembers it under the same freshness rule as a ref: tried
            // again only when its source or the reference CLI changes.
            Path noRef = Path.of("target/genrefs-noref", type, format, name);
            if (!force && upToDate(out, puml)) { ok++; continue; }
            if (!force && upToDate(noRef, puml)) { failCount++; continue; }

            // Reference math golden = StrictMath (fdlibm), NOT the x86 HotSpot
            // intrinsics. StrictMath is spec-guaranteed bit-reproducible on every
            // platform (its raison d'etre) ; the SSE/AVX Math intrinsics are x86-only
            // and would lock the golden to x86 (cf. JDK-8170430 : the x86 pow() stub
            // is inconsistent with fdlibm pow()). Disabling them makes the reference
            // corpus regenerable byte-identically on any machine, and matchable by the
            // wasm classlib's fdlibm ports (StrictMath by construction).
            List<String> cmd = new ArrayList<>(List.of(JAVA,
                    "-XX:+UnlockDiagnosticVMOptions",
                    "-XX:DisableIntrinsic=_dsin,_dcos,_dtan,_dpow,_dlog,_dlog10,_dexp,_dtanh,_dcbrt",
                    "-Djava.awt.headless=true",
                    "-Dsun.awt.fontconfig=" + jdkFontconfig.toAbsolutePath(),
                    "-Duser.timezone=UTC",
                    "-Dplantuml.now=" + testDate,
                    "-Duser.language=" + lLang, "-Duser.country=" + lCountry,
                    "-Dplantuml.tim.random.seeds=" + seeds,
                    "-cp", wrapperCp));
            if (format.equals("graphml")) {
                // GraphML: API via GraphmlRefHarness (empty output/exit!=0 -> NO_REF).
                cmd.add("GraphmlRefHarness");
            } else {
                cmd.add("PlantumlFontWrapper");
                cmd.addAll(fontArgs);
                for (String tok : cliFlag.split(" ")) cmd.add(tok);   // e.g. "--format html5"
                cmd.add("-charset"); cmd.add("UTF-8"); cmd.add("-pipe");
            }
            int rc = run(cmd, env, puml, out);
            boolean nonEmpty = Files.exists(out) && Files.size(out) > 0;
            boolean good = rc == 0 && nonEmpty && (!"svg".equals(format) || svgHeaderOk(out));
            if (good) {
                ok++;
                Files.deleteIfExists(noRef);
            } else {
                Files.deleteIfExists(out);
                Files.createDirectories(noRef.getParent());
                Files.writeString(noRef, "the reference CLI wrote no output (exit " + rc + ")\n");
                System.err.println("[gen_refs] " + (format.equals("graphml") ? "NO_REF " : "FAIL ") + name);
                failCount++;
            }
        }
        System.out.println("[gen_refs] " + ok + "/" + n + " OK, " + failCount + " FAIL -> " + outDir + "/");
    }

    /** FORMAT -> {CLI flag, extension}. NB: -ttxt (ATXT), -tutxt (UTXT); html5 via
     *  --format html5; braille via --braille (1.2026.6: CliFlag.T_BRAILLE = "--braille",
     *  the old --tbraille is UNKNOWN to the CLI -> silent png fallback, wrong refs). */
    static String[] formatFlag(String format) {
        return switch (format) {
            case "svg"     -> new String[]{"-tsvg", "svg"};
            case "atxt"    -> new String[]{"-ttxt", "atxt"};
            case "utxt"    -> new String[]{"-tutxt", "utxt"};
            case "png"     -> new String[]{"-tpng", "png"};
            case "html5"   -> new String[]{"--format html5", "html5"};
            case "braille" -> new String[]{"--braille", "braille"};
            default        -> new String[]{"-t" + format, format};
        };
    }

    /** Compile source -> class if the class is missing or the source is newer. */
    static void compileIfStale(Path src, Path cls, String cp, Path outDir) throws Exception {
        if (!Files.exists(src)) return;
        if (Files.exists(cls) && !newer(src, cls)) return;
        Files.createDirectories(outDir);
        List<String> cmd = new ArrayList<>(List.of(JAVAC));
        if (cp != null && !cp.isEmpty()) { cmd.add("-cp"); cmd.add(cp); }
        cmd.add("-d"); cmd.add(outDir.toString()); cmd.add(src.toString());
        run(cmd, null, null, null);
    }

    /** PatchXxxCalls --overlay JAR cli-overlay (compiles the patcher if needed,
     *  then applies if the stamp is stale: JAR or patcher newer). */
    static void applyOverlay(String patcher, String tag, String asmCp) throws Exception {
        Path pkg = Path.of("patches/plantuml");
        Path src = pkg.resolve(patcher + ".java");
        Path cls = pkg.resolve(patcher + ".class");
        if (newer(src, cls)) run(List.of(JAVAC, "-cp", asmCp, "-d", pkg.toString(), src.toString()), null, null, null);
        Path stamp = CLI_OVERLAY.resolve("." + tag + "-overlay.stamp");
        if (!Files.exists(stamp) || newer(JAR, stamp) || newer(cls, stamp)) {
            System.out.println("[gen_refs] " + patcher + " --overlay -> cli-overlay");
            run(List.of(JAVA, "-cp", pkg + ":" + asmCp, patcher, "--overlay", JAR.toString(), CLI_OVERLAY.toString()),
                    null, null, null);
            Files.createDirectories(CLI_OVERLAY);
            Files.writeString(stamp, "");
        }
    }

    /** PatchPdfDeterminism --overlay: pins the PDF version/date/id. COMPOSES on
     *  the PdfEncryption.class written by the random overlay; so re-run too if
     *  one of the 3 composed classes in cli-overlay is newer than the stamp
     *  (e.g. random regenerated PdfEncryption without the PDF pin). */
    static void applyPdfOverlay(String asmCp) throws Exception {
        Path pkg = Path.of("patches/plantuml");
        Path src = pkg.resolve("PatchPdfDeterminism.java");
        Path cls = pkg.resolve("PatchPdfDeterminism.class");
        if (newer(src, cls)) run(List.of(JAVAC, "-cp", asmCp, "-d", pkg.toString(), src.toString()), null, null, null);
        Path stamp = CLI_OVERLAY.resolve(".pdf-overlay.stamp");
        boolean stale = !Files.exists(stamp) || newer(JAR, stamp) || newer(cls, stamp);
        for (String n : new String[]{"org/openpdf/text/Document.class",
                "org/openpdf/text/pdf/PdfEncryption.class", "org/openpdf/text/pdf/PdfDate.class"}) {
            Path composed = CLI_OVERLAY.resolve(n);
            if (Files.exists(composed) && newer(composed, stamp)) stale = true;
        }
        if (stale) {
            System.out.println("[gen_refs] PatchPdfDeterminism --overlay -> cli-overlay");
            run(List.of(JAVA, "-cp", pkg + ":" + asmCp, "PatchPdfDeterminism", "--overlay",
                    JAR.toString(), CLI_OVERLAY.toString()), null, null, null);
            Files.createDirectories(CLI_OVERLAY);
            Files.writeString(stamp, "");
        }
    }

    /** ASM 9.8 (asm + asm-tree + asm-analysis) from ~/.m2, joined by ':' (empty if absent). */
    static String asmClasspath() throws IOException {
        List<String> jars = new ArrayList<>();
        for (String a : new String[]{"asm", "asm-tree", "asm-analysis"}) {
            Path j = M2.resolve("org/ow2/asm/" + a + "/" + ASM_VER + "/" + a + "-" + ASM_VER + ".jar");
            if (Files.exists(j)) jars.add(j.toString());
        }
        return jars.size() == 3 ? String.join(":", jars) : "";
    }

    /** Ref up to date: exists, non-empty, newer than the puml and than the
     *  inputs pin (the reference CLI and the date/locale/seeds pins). */
    static boolean upToDate(Path out, Path puml) throws IOException {
        if (!Files.exists(out) || Files.size(out) == 0) return false;
        FileTime t = Files.getLastModifiedTime(out);
        if (t.compareTo(Files.getLastModifiedTime(puml)) <= 0) return false;
        for (String pin : new String[]{INPUTS_PIN.toString()}) {
            Path p = Path.of(pin);
            if (Files.exists(p) && t.compareTo(Files.getLastModifiedTime(p)) <= 0) return false;
        }
        return true;
    }

    static boolean svgHeaderOk(Path out) throws IOException {
        byte[] b = Files.readAllBytes(out);
        String head = new String(b, 0, Math.min(64, b.length), StandardCharsets.UTF_8);
        return head.contains("<svg") || head.contains("<?xml") || head.contains("<?plantuml");
    }

    static boolean newer(Path a, Path b) throws IOException {
        if (!Files.exists(a)) return false;
        if (!Files.exists(b)) return true;
        return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b)) > 0;
    }

    /** exec with optional env/stdin/stdout. Render (out != null): stderr
     *  captured and its tail printed on a failure, rc returned to the caller.
     *  Compile/overlay (out == null): stderr inherited (show errors), failure = fatal. */
    static int run(List<String> cmd, java.util.Map<String, String> env, Path in, Path out)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (env != null) pb.environment().putAll(env);
        if (in != null) pb.redirectInput(in.toFile());
        Path err = out == null ? null : out.resolveSibling(out.getFileName() + ".stderr");
        if (out != null) {
            pb.redirectOutput(out.toFile());
            pb.redirectError(err.toFile());
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        int rc = pb.start().waitFor();
        if (err != null) {
            // Kept only for a failure: its tail tells why the CLI produced no ref.
            if (rc != 0 || Files.size(out) == 0) {
                List<String> lines = Files.readAllLines(err, StandardCharsets.ISO_8859_1);
                for (String l : lines.subList(Math.max(0, lines.size() - 8), lines.size()))
                    System.err.println("[gen_refs]   cli: " + l);
            }
            Files.deleteIfExists(err);
        }
        if (rc != 0 && out == null) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
        return rc;
    }

    static String javaBin(String tool) {
        String home = System.getProperty("java.home");
        Path p = Path.of(home, "bin", tool);
        return Files.exists(p) ? p.toString() : tool;
    }

    static String readTrim(Path p, String def) throws IOException {
        if (!Files.exists(p)) return def;
        String s = Files.readString(p).trim();
        return s.isEmpty() ? def : s;
    }

    static void fail(String msg, int code) { System.err.println("error: " + msg); System.exit(code); }

    /** Fetch the pristine PlantUML jar into ~/.m2 (Maven Central, PINNED sha256)
     *  if absent; verify the sha256 in all cases. Mirror of Build.fetchPristineJar
     *  (the wrapper compiles against this jar; ~/.m2 is not persisted across docker run). */
    static void fetchPristineJar(Path jar) throws Exception {
        if (!Files.exists(jar)) {
            String url = "https://repo1.maven.org/maven2/net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar";
            System.out.println("[gen_refs] pristine PlantUML jar absent -> " + url);
            Files.createDirectories(jar.getParent());
            try (var in = java.net.URI.create(url).toURL().openStream()) { Files.copy(in, jar); }
        }
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] dg = md.digest(Files.readAllBytes(jar));
        StringBuilder hex = new StringBuilder();
        for (byte b : dg) hex.append(String.format("%02x", b));
        if (!PLANTUML_SHA256.equals(hex.toString())) fail("unexpected pristine jar sha256: " + hex, 1);
    }

    static final Path INPUTS_PIN = Path.of("target/.genrefs-inputs.pin");

    /** Content fingerprint of everything a ref depends on besides its
     *  source: the date/locale/seeds pins, the pristine jar, the overlays and
     *  wrappers compiled from our patchers, the pinned fonts and fontconfig,
     *  the dot binary, the JDK and xelatex.
     *  Rewritten only when it changes, so its mtime marks the last change and
     *  upToDate() regenerates exactly the refs made before it. A missing pin
     *  is recorded with an old date: the refs in place were made by the
     *  current machinery. */
    static boolean inputsPinned;

    static void inputsPin(Path dot) throws Exception {
        if (inputsPinned) return;
        inputsPinned = true;
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        List<Path> files = new ArrayList<>(List.of(JAR, Path.of("tests/.test_date"), Path.of("tests/.test_locale"),
                Path.of("target/.genrefs-seeds.pin"), Path.of("tests/fonts.conf"),
                Path.of("tests/jdk-fontconfig.properties"), dot,
                Path.of("build-tools/PlantumlFontWrapper.java"), Path.of("build-tools/GraphmlRefHarness.java")));
        for (Path dir : new Path[]{CLI_OVERLAY, Path.of("tests/fonts")})
            if (Files.isDirectory(dir))
                try (var w = Files.walk(dir)) {
                    w.filter(Files::isRegularFile).filter(f -> !f.getFileName().toString().endsWith(".stamp"))
                            .sorted().forEach(files::add);
                }
        for (Path f : files) {
            md.update(f.toString().getBytes(StandardCharsets.UTF_8));
            if (Files.isRegularFile(f)) md.update(Files.readAllBytes(f));
        }
        md.update((System.getProperty("java.vendor") + " " + System.getProperty("java.vm.version")).getBytes(StandardCharsets.UTF_8));
        try {
            Process p = new ProcessBuilder("xelatex", "--version").redirectErrorStream(true).start();
            md.update(p.getInputStream().readAllBytes());
            p.waitFor();
        } catch (IOException noXelatex) {
            md.update("no xelatex".getBytes(StandardCharsets.UTF_8));
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        Files.createDirectories(INPUTS_PIN.getParent());
        if (!Files.exists(INPUTS_PIN)) {
            Files.writeString(INPUTS_PIN, hex.toString());
            Files.setLastModifiedTime(INPUTS_PIN, FileTime.fromMillis(0));
        } else if (!Files.readString(INPUTS_PIN).equals(hex.toString())) {
            System.out.println("[gen_refs] the reference CLI changed (jar, overlays, fonts, dot, JDK or xelatex):"
                    + " its refs are regenerated");
            Files.writeString(INPUTS_PIN, hex.toString());
        }
    }
}
