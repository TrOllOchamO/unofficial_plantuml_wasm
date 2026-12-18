// PROVENANCE: home-grown harness. Category: test. Source-launch from the root:
//   java tests/ApiByteCases.java        (up-to-date dist/full/plantuml.wasm required,
//                                       or the wasm named by env PLANTUML_WASM)
//
// BYTE-IDENTITY test cases for the render-puml API arguments that have no
// corpus coverage (themes / includes / ...). For each case:
//   1. reference CLI: pristine jar + font wrapper + clock cli-overlay
//      (the SAME machinery as tests/GenRefs.java, prepared by it), with
//      cwd = the case folder -> the CLI reads the theme/include as a LOCAL FILE.
//   2. wasm: a .typ calling render-puml(src, resources: bytes) via
//      typst eval -> same bytes expected (key = the reference as written;
//      a theme = its puml-theme-NAME.puml file, as in the CLI's cwd).
//   3. byte-for-byte comparison (the project's contract).
//
// The date/locale/fontconfig pins are the harness's (tests/.test_date,
// tests/.test_locale, tests/fonts.conf) - gen_refs/gen_ours parity.

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class ApiByteCases {

    /** The wasm under test: the configs/full.properties build unless PLANTUML_WASM names
     *  another one. Passed to examples/typst/lib.typ as the plantuml-wasm input. */
    static final String WASM = System.getenv().getOrDefault("PLANTUML_WASM", "dist/full/plantuml.wasm");
    static final String WASM_INPUT = "plantuml-wasm=/" + WASM;

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final Path CASES = Path.of("target/api-cases");
    static final String JAR = System.getProperty("user.home")
            + "/.m2/repository/net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar";

    static String testDate, lang, country, locale;
    static int failures = 0;
    static int total = 0;

    /** Shared prep (also used by tests/CliArgsCases.java): pinned CLI machinery
     *  + fontconfig rematerialization + date/locale pins into the statics. */
    static void prep() throws Exception {
        if (!Files.exists(Path.of(WASM))) {
            System.err.println("error: " + WASM + " missing - build first (make build CONFIG=configs/full.properties)");
            System.exit(1);
        }
        // CLI machinery (pristine jar + clock+random cli-overlay + font wrapper +
        // materialized fontconfig): `GenRefs --prep-only` prepares it WITHOUT the
        // GRAPHVIZ_DOT guard or the render loop (our cases are sequence, no `dot`
        // needed). Always called: it owns the staleness rules (file dates AND the
        // jar identity) and is a no-op when everything is current.
        exec(List.of("java", "tests/GenRefs.java", "--prep-only"), null, null);
        // ALWAYS rematerialize the fontconfig with the CURRENT absolute path: a
        // file inherited from a container run points at /work/tests/fonts, invisible
        // from the host -> the JDK loses the Bold faces (synthetic bold ~+7%, wrong
        // refs on any bold text). Same in GenRefs.java (gen_refs/api-cases parity).
        // deleteIfExists first: a container run's file belongs to root (writeString
        // would fail AccessDenied; the delete goes through - the folder is ours).
        Path matFc = Path.of(".cache/build/jdk-fontconfig.materialized.properties");
        Files.createDirectories(matFc.getParent());
        Files.deleteIfExists(matFc);
        Files.writeString(matFc,
                Files.readString(Path.of("tests/jdk-fontconfig.properties"))
                        .replace("@FONTPATH@", Path.of("tests/fonts").toAbsolutePath().toString()));
        testDate = readTrim("tests/.test_date");
        locale = readTrim("tests/.test_locale");
        if (locale.isEmpty()) locale = "en-US";
        String[] lp = locale.split("[-_]");
        lang = lp[0];
        country = lp.length > 1 ? lp[1] : "";
    }

    public static void main(String[] args) throws Exception {
        if (List.of(args).contains("--user-files")) buildUserFiles();
        prep();

        if (List.of(args).contains("--zero-font-corpus")) {
            zeroFontCorpus();
            return;
        }
        if (List.of(args).contains("--stripped-embeds")) {
            strippedEmbeds();
            return;
        }
        if (List.of(args).contains("--user-files")) {
            userFiles();
            return;
        }

        // INDEPENDENT cases (dedicated folders, no mutated statics since the
        // locales became parameters) -> pool. Each case spawns ~2 processes
        // (CLI JVM + typst eval): the parallelism mostly amortizes their
        // startups.
        // NO `!theme X from <dir>` case: the CLI itself NPEs in pipe mode
        // (loadFileTheme, getInputFile null) -> no ground truth. Our shadow
        // does serve the staged bytes (improvement documented in lib.typ,
        // outside byte parity).
        interface Case { void run() throws Exception; }
        Case[] cases = {
            ApiByteCases::caseLocale, ApiByteCases::caseLocaleJa, ApiByteCases::caseLocaleNoCountry,
            ApiByteCases::caseTheme, ApiByteCases::caseThemeBundled,
            ApiByteCases::caseGetAllThemes,
            ApiByteCases::caseIncludeVariable, ApiByteCases::caseInclude,
            ApiByteCases::caseIncludeChain, ApiByteCases::caseIncludesub,
            ApiByteCases::caseIncludeWrapped,
            ApiByteCases::caseImportZip, ApiByteCases::caseImportMissing,
            ApiByteCases::caseHelpThemes, ApiByteCases::caseIncludeUrlRefused,
            ApiByteCases::caseCrashParity,
            ApiByteCases::caseDateTime,
            ApiByteCases::caseLoadJson, ApiByteCases::caseFileExists,
            ApiByteCases::caseFiledate,
            ApiByteCases::caseStdlibC4, ApiByteCases::caseStdlibSprite,
            ApiByteCases::caseSeedsDefault,
            ApiByteCases::caseSeedsCustom, ApiByteCases::caseSeedsMultiSite,
            ApiByteCases::caseFonts, ApiByteCases::caseFontInline,
            ApiByteCases::caseFontsOtf, ApiByteCases::caseFontsOtfPng,
            ApiByteCases::caseFontsOtfPngDpi, ApiByteCases::caseFontsOtfPngScale,
            ApiByteCases::caseFontsOtfEps, ApiByteCases::caseFontsOtfCircledSvg,
            ApiByteCases::caseGlyphLargePng, ApiByteCases::caseFontsListed, ApiByteCases::caseFontsListedPng,
            ApiByteCases::caseImgJpeg, ApiByteCases::caseImgJpegBad, ApiByteCases::caseImgJpegPdf,
            ApiByteCases::caseLimitSize, ApiByteCases::caseRenderIsolation,
            ApiByteCases::caseLongSupplementaryText,
        };
        var pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
        var futs = new ArrayList<java.util.concurrent.Future<?>>();
        for (Case c : cases) futs.add(pool.submit(() -> { c.run(); return null; }));
        for (String[] lib : STDLIB_LIBS)
            futs.add(pool.submit(() -> { caseStdlibLib(lib[0], lib[1]); return null; }));
        for (String loc : LOCALES)
            futs.add(pool.submit(() -> { caseLocaleNames(loc); return null; }));
        for (String[] fs : FACTORY_SMOKES)
            futs.add(pool.submit(() -> { caseFactorySmoke(fs[0], fs[1]); return null; }));
        pool.shutdown();
        // A case that throws is a failure with its trace, and the others
        // still finish: the total is always printed.
        for (var f : futs) {
            try { f.get(); }
            catch (java.util.concurrent.ExecutionException e) {
                synchronized (ApiByteCases.class) {
                    total++;
                    failures++;
                    System.err.println("[api-cases] a case threw:");
                    e.getCause().printStackTrace();
                }
            }
        }

        // Machine-readable recap line (parsed by tests/MeasureAll.java).
        System.out.println("[api-cases] TOTAL : " + (total - failures) + "/" + total);
        if (failures > 0) { System.err.println("[api-cases] " + failures + " FAILURE(S)"); System.exit(1); }
        System.out.println("[api-cases] OK: all cases byte-identical to the CLI");
    }

    /** MODE --zero-font-corpus: the WHOLE sequence corpus rendered by a
     *  `feature.fonts.default=none` build with the 12 DejaVu faces provided via
     *  the `fonts` arg, compared byte-for-byte to the COMMITTED CLI refs.
     *  Guard: first checks the wasm really is zero-font (a probe WITHOUT the
     *  arg must DIVERGE from the ref - otherwise the fonts are embedded and the
     *  test would prove nothing). 036/063 excluded (`<img:>`, embed.images axis). */
    static void zeroFontCorpus() throws Exception {
        Path dir = caseDir("zero-font-corpus");
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        String fontList = "(\n" + String.join(",\n", new String[]{
                fontRead("DejaVuSans.ttf"), fontRead("DejaVuSans-Bold.ttf"),
                fontRead("DejaVuSans-Oblique.ttf"), fontRead("DejaVuSans-BoldOblique.ttf"),
                fontRead("DejaVuSansMono.ttf"), fontRead("DejaVuSansMono-Bold.ttf"),
                fontRead("DejaVuSansMono-Oblique.ttf"), fontRead("DejaVuSansMono-BoldOblique.ttf"),
                fontRead("DejaVuSerif.ttf"), fontRead("DejaVuSerif-Bold.ttf"),
                fontRead("DejaVuSerif-Italic.ttf"), fontRead("DejaVuSerif-BoldItalic.ttf")}) + ")";
        Files.writeString(dir.resolve("entry.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/tests/corpus/sequence-diagram/\" + sys.inputs.entry + \".puml\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: \"" + locale
                + "\", fonts: " + fontList + "))) <bytes>\n");
        Files.writeString(dir.resolve("probe.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/tests/corpus/sequence-diagram/sequence-diagram-001.puml\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: \"" + locale
                + "\"))) <bytes>\n");

        // Guard: probe WITHOUT the fonts arg.
        byte[] probe = typstQuery(dir.resolve("probe.typ"), null);
        byte[] ref001 = Files.readAllBytes(Path.of("tests/refs/sequence-diagram/sequence-diagram-001.svg"));
        if (java.util.Arrays.equals(probe, ref001)) {
            System.err.println("[api-cases] zero-font-corpus: the wasm contains the EMBEDDED fonts - "
                    + "build `make build CONFIG=configs/zero-embed-sequence.properties` and run with PLANTUML_WASM=dist/zero-embed-sequence/plantuml.wasm");
            System.exit(2);
        }

        Set<String> skip = Set.of("sequence-diagram-036", "sequence-diagram-063");   // <img:> (embed.images)
        int ok = 0, ko = 0, skipped = 0;
        try (var s = Files.newDirectoryStream(Path.of("tests/corpus/sequence-diagram"), "*.puml")) {
            List<Path> entries = new ArrayList<>();
            s.forEach(entries::add);
            entries.sort(java.util.Comparator.comparing(Path::toString));
            for (Path puml : entries) {
                String name = puml.getFileName().toString().replace(".puml", "");
                if (skip.contains(name)) { skipped++; continue; }
                Path ref = Path.of("tests/refs/sequence-diagram/" + name + ".svg");
                if (!Files.exists(ref)) { skipped++; continue; }
                byte[] ours = typstQuery(dir.resolve("entry.typ"), name);
                if (java.util.Arrays.equals(ours, Files.readAllBytes(ref))) ok++;
                else { ko++; System.err.println("[api-cases] zero-font-corpus DIFF: " + name); }
            }
        }
        System.out.println("[api-cases] zero-font-corpus: " + ok + " byte-identical / " + ko
                + " gaps / " + skipped + " excluded (embed.images)");
        if (ko > 0) System.exit(1);
    }

    /** MODE --stripped-embeds: proves that feature.embed.stdlib=none and
     *  feature.embed.themes=none really STRIP (axis OFF = 0 symbols, not just
     *  a dead branch) on a `configs/zero-embed-sequence.properties` build. Two
     *  levels of proof: (1) the wasm bytes no longer contain the
     *  res_StdlibData / res_ThemeData bridges (names visible in a dev build,
     *  name section); (2) the behavior probes: `!include <office/...>` and
     *  `!theme minty` must produce the error banner, not a render; (3) a
     *  theme passed as a resource renders like the CLI's bundled one. Inverse
     *  guard: if res_StdlibData is present, the current wasm embeds the stdlib
     *  and the mode refuses (it would prove nothing). */
    static void strippedEmbeds() throws Exception {
        byte[] wasm = Files.readAllBytes(Path.of(WASM));
        if (bytesContain(wasm, "res_StdlibData")) {
            System.err.println("[api-cases] stripped-embeds: the wasm EMBEDS the stdlib - build with "
                    + "`make build CONFIG=configs/zero-embed-sequence.properties` (PLANTUML_WASM=dist/zero-embed-sequence/plantuml.wasm)");
            System.exit(2);
        }
        if (bytesContain(wasm, "res_ThemeData")) {
            System.err.println("[api-cases] stripped-embeds: res_ThemeData present despite embed.themes=none");
            System.exit(1);
        }

        // The zero-embed build also carries zero fonts: the probe provides the
        // DejaVu faces at call time, like every render on this variant. The
        // behavior probe renders a NORMAL diagram whose title/note quote
        // %get_all_theme() / %get_all_stdlib(): on an embedded build they list
        // "minty" / "office", on a stripped build both lists are empty (no
        // error banner involved, so the probe is insensitive to the banner
        // rendering path of minimal variants).
        String fontsArg = "fonts: (\n" + String.join(",\n", new String[]{
                fontRead("DejaVuSans.ttf"), fontRead("DejaVuSans-Bold.ttf"),
                fontRead("DejaVuSans-Oblique.ttf"), fontRead("DejaVuSans-BoldOblique.ttf")}) + ")";

        Path dir = caseDir("stripped-embeds");
        Files.writeString(dir.resolve("case.puml"),
                "@startuml\ntitle T=%get_all_theme()\nnote left of Alice : S=%get_all_stdlib()\n"
                + "Alice -> Bob\n@enduml\n");
        String out = new String(wasmRender(dir, fontsArg), java.nio.charset.StandardCharsets.UTF_8);
        boolean stdlibStripped = !out.contains("office");
        boolean themeStripped = !out.contains("minty");
        boolean rendered = out.contains("Alice") && !out.contains("crashed");

        System.out.println("[api-cases] stripped-embeds: res_ bridges absent; probe "
                + (rendered ? "rendered" : "FAILED") + "; stdlib "
                + (stdlibStripped ? "empty (stripped)" : "LISTED (NOT stripped!)")
                + "; themes " + (themeStripped ? "empty (stripped)" : "LISTED (NOT stripped!)"));

        // A theme left out of the binary stays usable: the host passes its
        // bytes (resources, key = bare name) and the render must equal the
        // CLI's, which loads the same theme from its jar.
        Path tdir = caseDir("theme-as-resource");
        Files.write(tdir.resolve("puml-theme-minty.puml"), jarResource("themes/puml-theme-minty.puml"));
        Files.writeString(tdir.resolve("case.puml"), "@startuml\n!theme minty\nAlice -> Bob : themed\n@enduml\n");
        int before = failures;
        compare("theme-as-resource", cliRender(tdir, tdir.resolve("case.puml")), wasmRender(tdir, fontsArg
                + ", resources: (\"minty\": read(\"/" + rel(tdir) + "/puml-theme-minty.puml\", encoding: none))"), tdir);
        // A format left out of the binary: render returns 1 with a message
        // naming the key to turn on, and Typst stops on it.
        Path fdir = caseDir("format-not-compiled");
        Files.writeString(fdir.resolve("case.puml"), "@startuml\nAlice -> Bob\n@enduml\n");
        String err = wasmFailure(fdir, fontsArg + ", format: \"png\"");
        boolean refused = err != null && err.contains("output format 'png' not compiled in this build (feature.format.png=false)");
        System.out.println("[api-cases] format-not-compiled : " + (refused ? "OK (return code 1, message)" : "FAILED: " + err));
        if (!rendered || !stdlibStripped || !themeStripped || !refused || failures > before) System.exit(1);
    }

    /** MODE --user-files: font and theme FILES named in a configuration are
     *  embedded and act like the CLI's installed fonts / cwd theme. Builds
     *  tests/configs/user-files.properties (after extracting its DejaVu Sans
     *  Condensed faces into target/user-files/), then renders WITHOUT any
     *  fonts or resources argument: (1) a diagram in the embedded font
     *  family, bold title and italic text, byte-identical to the CLI given
     *  the same faces; (2) `!theme corp` from the embedded theme file,
     *  byte-identical to the CLI reading puml-theme-corp.puml in its cwd;
     *  (3) %get_all_theme lists the embedded themes (minty, corp) only;
     *  (4) LICENSE.md names the embedded files in its Caution. */
    static void userFiles() throws Exception {
        String expected = "dist/user-files/plantuml.wasm";
        if (!WASM.equals(expected)) {
            System.err.println("[api-cases] user-files: run with PLANTUML_WASM=" + expected);
            System.exit(2);
        }
        Path[] ttfs = extractCondensed(Path.of("target/user-files"));
        int before = failures;

        Path fdir = caseDir("user-font-embedded");
        Files.writeString(fdir.resolve("case.puml"), "@startuml\nskinparam defaultFontName DejaVu Sans Condensed\n"
                + "title Condensed metrics\nAlice -> Bob : <i>hello condensed</i>\n@enduml\n");
        List<String> extraFonts = new ArrayList<>();
        for (Path t : ttfs) extraFonts.add(t.toAbsolutePath().toString());
        compare("user-font-embedded", cliRender(fdir, fdir.resolve("case.puml"), List.of(), extraFonts),
                wasmRender(fdir, ""), fdir);

        Path tdir = caseDir("user-theme-embedded");
        Files.copy(Path.of("tests/assets/themes/puml-theme-corp.puml"), tdir.resolve("puml-theme-corp.puml"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(tdir.resolve("case.puml"), "@startuml\n!theme corp\nAlice -> Bob : themed\n@enduml\n");
        compare("user-theme-embedded", cliRender(tdir, tdir.resolve("case.puml")), wasmRender(tdir, ""), tdir);

        Path ldir = caseDir("user-theme-list");
        Files.writeString(ldir.resolve("case.puml"), "@startuml\ntitle T=%get_all_theme()\nAlice -> Bob\n@enduml\n");
        String listed = new String(wasmRender(ldir, ""), java.nio.charset.StandardCharsets.UTF_8);
        boolean listOk = listed.contains("corp") && listed.contains("minty") && !listed.contains("cerulean");
        System.out.println("[api-cases] user-theme-list : " + (listOk ? "corp + minty only" : "WRONG LIST"));

        String lic = Files.readString(Path.of("dist/user-files/licenses/LICENSE.md"));
        boolean licOk = lic.contains("## Caution") && lic.contains("tests/assets/themes/puml-theme-corp.puml")
                && lic.contains("target/user-files/DejaVuSansCondensed.ttf");
        System.out.println("[api-cases] user-files-license : " + (licOk ? "files named in Caution" : "MISSING"));
        if (failures > before || !listOk || !licOk) System.exit(1);
    }

    /** --user-files, before prep() (which needs the wasm): the condensed
     *  faces the configuration names, then the build. */
    static void buildUserFiles() throws Exception {
        extractCondensed(Files.createDirectories(Path.of("target/user-files")));
        int rc = new ProcessBuilder("java", "build-tools/Build.java", "--native", "--online", "-q",
                "tests/configs/user-files.properties").inheritIO().start().waitFor();
        if (rc != 0) { System.err.println("[api-cases] user-files: build failed (rc=" + rc + ")"); System.exit(1); }
    }

    static boolean bytesContain(byte[] hay, String needle) {
        byte[] n = needle.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i <= hay.length - n.length; i++) {
            for (int j = 0; j < n.length; j++)
                if (hay[i + j] != n[j]) continue outer;
            return true;
        }
        return false;
    }

    /** ISOLATION between renders: in the SAME typst document (same wasm
     *  instance, reused memory), a 1st render (source A, condensed fonts) then a
     *  2nd (DIFFERENT source B, WITHOUT fonts). The 2nd must NOT inherit the
     *  1st's fonts -> it must be BYTE-IDENTICAL to the STANDALONE render of
     *  source B (separate document = fresh instance). Distinct sources on
     *  purpose: typst memoizes two calls with the SAME source (collapsing
     *  them), which would mask the test - proven to be typst memoization, not a
     *  state leak. */
    static void caseRenderIsolation() throws Exception {
        Path dir = caseDir("isolation");
        Path[] ttfs = extractCondensed(dir);
        Files.writeString(dir.resolve("srcA.puml"),
                "@startuml\nskinparam defaultFontName DejaVu Sans Condensed\nAlice -> Bob : first\n@enduml\n");
        Files.writeString(dir.resolve("srcB.puml"), "@startuml\nCarol -> Dave : second\n@enduml\n");
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        StringBuilder fontsArg = new StringBuilder("(");
        for (Path t : ttfs)
            fontsArg.append("read(\"/").append(rel(dir)).append("/").append(t.getFileName()).append("\", encoding: none), ");
        fontsArg.append(")");
        // MIXED document: render A (fonts) THEN render B (without) in the same instance.
        Files.writeString(dir.resolve("mixed.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let a = read(\"/" + rel(dir) + "/srcA.puml\")\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(a, date: " + dateArg + ", locale: \"" + locale
                + "\", fonts: " + fontsArg + "))) <ra>\n"
                + "#metadata(array(render-puml(b, date: " + dateArg + ", locale: \"" + locale + "\"))) <rb>\n");
        // STANDALONE document of source B (no fonts) = the isolation truth.
        Files.writeString(dir.resolve("soloB.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(b, date: " + dateArg + ", locale: \"" + locale + "\"))) <rb>\n");
        byte[] mixedB = queryLabel(dir.resolve("mixed.typ"), "<rb>");
        byte[] soloB  = queryLabel(dir.resolve("soloB.typ"), "<rb>");
        compare("isolation(2nd render uncontaminated)", soloB, mixedB, dir);
    }

    static byte[] queryLabel(Path typ, String label) throws Exception {
        return decodeJsonBytes(exec(List.of("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", WASM_INPUT,
                "--in", typ.toString(), values(label)), null, null));
    }

    static String fontRead(String name) { return "read(\"/tests/fonts/" + name + "\", encoding: none)"; }

    static byte[] typstQuery(Path typ, String entryInput) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", WASM_INPUT));
        if (entryInput != null) { cmd.add("--input"); cmd.add("entry=" + entryInput); }
        cmd.addAll(List.of("--in", typ.toString(), values("<bytes>")));
        return decodeJsonBytes(exec(cmd, null, null));
    }

    // --- cases -------------------------------------------------------------

    /** `locale` arg: textual fields of %date(fmt) (EEEE/MMMM) in fr-FR -
     *  CLI -Duser.language=fr -Duser.country=FR <=> wasm locale:"fr-FR". */
    static void caseLocale() throws Exception {
        Path dir = caseDir("locale");
        String puml = "@startuml\ntitle %date(\"EEEE dd MMMM\")\nAlice -> Bob : bonjour\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        // The CLI receives fr/FR INSTEAD of the en-US pin (same other pins).
        byte[] ref = cliRenderLocale(dir, dir.resolve("case.puml"), "fr", "FR");
        byte[] ours = wasmRenderLocale(dir, "fr-FR");
        compare("locale", ref, ours, dir);
    }

    /** A locale with a language and no country ("fr"), as Typst's text.lang
     *  gives it: the CLI runs with -Duser.country= empty. Every NumberFormat
     *  used to throw "Currency not found: CYP" (TeaVM resolved the empty
     *  country to a territory with no ISO code: teavm patch,
     *  CountriesGenerator). */
    static void caseLocaleNoCountry() throws Exception {
        Path dir = caseDir("locale-no-country");
        String puml = "@startuml\ntitle %date(\"EEEE dd MMMM\")\nAlice -> Bob : bonjour\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRenderLocale(dir, dir.resolve("case.puml"), "fr", "");
        byte[] ours = wasmRenderLocale(dir, "fr");
        compare("locale-no-country", ref, ours, dir);
    }

    /** CHAINED includes + deduplicated `!include_once`: main includes a.iuml
     *  (twice, once) which itself includes b.iuml - each resolved path is
     *  served by its key in the `includes` arg. */
    static void caseIncludeChain() throws Exception {
        Path dir = caseDir("include-chain");
        Files.writeString(dir.resolve("a.iuml"), "!include b.iuml\nparticipant \"Alice\" as Alice #DDEEFF\n");
        Files.writeString(dir.resolve("b.iuml"), "skinparam sequenceArrowColor #AA00AA\n");
        String puml = "@startuml\n!include_once a.iuml\n!include_once a.iuml\nAlice -> Bob : chained\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"a.iuml\": read(\"/" + rel(dir) + "/a.iuml\", encoding: none), "
                + "\"b.iuml\": read(\"/" + rel(dir) + "/b.iuml\", encoding: none))");
        compare("include-chain", ref, ours, dir);
    }

    /** cliRender with a SPECIFIC locale (replaces the harness's en-US pin). */
    static byte[] cliRenderLocale(Path caseDir, Path puml, String lg, String ct) throws Exception {
        return cliRender(caseDir, puml, List.of(), List.of(), lg, ct);
    }

    /** wasmRender with a specific locale. */
    static byte[] wasmRenderLocale(Path caseDir, String loc) throws Exception {
        return wasmRender(caseDir, "", loc);
    }

    /** NON-LATIN locale: `%date("EEEE")` in ja-JP -> day name in kanji.
     *  Proves the `locale` arg carries beyond Latin locales (bundled CLDR). */
    static void caseLocaleJa() throws Exception {
        Path dir = caseDir("locale-ja");
        String puml = "@startuml\ntitle %date(\"EEEE\")\nAlice -> Bob : \\u3053\\u3093\\u306b\\u3061\\u306f\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRenderLocale(dir, dir.resolve("case.puml"), "ja", "JP");
        byte[] ours = wasmRenderLocale(dir, "ja-JP");
        compare("locale-ja", ref, ours, dir);
    }

    /** BUNDLED THEME: `!theme minty` WITHOUT providing anything - the
     *  feature.embed.themes axis (all in the full build) embeds the jar's themes,
     *  the shadow's bundled branch serves them at the upstream priority. */
    static void caseThemeBundled() throws Exception {
        Path dir = caseDir("theme-bundled");
        String puml = "@startuml\n!theme minty\nAlice -> Bob : themed\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        // CLI: the minty theme is IN the jar -> loaded natively, like us.
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("theme-bundled", ref, ours, dir);
    }

    /** `%get_all_theme()`: the list of bundled themes (sorted names from the
     *  jar scan on the CLI side, embedded ThemeData on the wasm side), fully
     *  rendered. */
    static void caseGetAllThemes() throws Exception {
        Path dir = caseDir("get-all-theme");
        String puml = "@startuml\ntitle %get_all_theme()\nAlice -> Bob : theme list\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("get-all-theme", ref, ours, dir);
    }

    /** VARIABLE-path INCLUDE: `!$p = "x.iuml"` then `!include $p`. The
     *  `includes` arg key = the path AFTER variable expansion ("x.iuml"). */
    static void caseIncludeVariable() throws Exception {
        Path dir = caseDir("include-var");
        Files.writeString(dir.resolve("colors.iuml"), "skinparam sequenceArrowColor #3366CC\n");
        String puml = "@startuml\n!$p = \"colors.iuml\"\n!include $p\nAlice -> Bob : var include\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"colors.iuml\": read(\"/" + rel(dir) + "/colors.iuml\", encoding: none))");
        compare("include-var", ref, ours, dir);
    }

    /** `!includesub file!SUBPART`: the reference carries a !SUB suffix, but
     *  the FILE read is the bare path - the `resources:` dict key is therefore
     *  "parts.iuml" (upstream splits the !SUB off before resolution). Pins the
     *  key convention for suffixed references. */
    static void caseIncludesub() throws Exception {
        Path dir = caseDir("includesub");
        Files.writeString(dir.resolve("parts.iuml"),
                "!startsub COLORS\nskinparam sequenceArrowColor #AA3366\n!endsub\n"
                + "!startsub OTHER\nskinparam sequenceArrowColor #000000\n!endsub\n");
        String puml = "@startuml\n!includesub parts.iuml!COLORS\nAlice -> Bob : sub include\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"parts.iuml\": read(\"/" + rel(dir) + "/parts.iuml\", encoding: none))");
        compare("includesub", ref, ours, dir);
    }

    /** `%load_json("file")`: the CLI reads the file from the cwd, the wasm
     *  the bytes of the `resources:` dict; the second call (MISSING file) must
     *  fall back to the default JSON on BOTH sides. */
    static void caseLoadJson() throws Exception {
        Path dir = caseDir("load-json");
        Files.writeString(dir.resolve("data.json"), "{\"msg\": \"from-json-file\", \"n\": 7}\n");
        String puml = "@startuml\n"
                + "!$d = %load_json(\"data.json\")\n"
                + "!$m = %load_json(\"absent.json\")\n"
                + "Alice -> Bob : $d.msg ($d.n) / missing=[%json_key_exists($m, \"msg\")]\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"data.json\": read(\"/" + rel(dir) + "/data.json\", encoding: none))");
        compare("load-json", ref, ours, dir);
    }

    /** `%file_exists`: the `resources:` dict plays the CLI's cwd, key
     *  presence <=> file presence. Probes both present AND absent. */
    static void caseFileExists() throws Exception {
        Path dir = caseDir("file-exists");
        Files.writeString(dir.resolve("marker.txt"), "here\n");
        String puml = "@startuml\n"
                + "title [%file_exists(\"marker.txt\")]-[%file_exists(\"absent.txt\")]\n"
                + "Alice -> Bob : exists probe\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"marker.txt\": read(\"/" + rel(dir) + "/marker.txt\", encoding: none))");
        compare("file-exists", ref, ours, dir);
    }

    /** FULL embedded stdlib (feature.embed.stdlib=all in the full build): `!include
     *  <C4/C4_Context>` restyles the sequence (C4 skinparams applied) without
     *  the svek engine - the CLI has the stdlib natively, nothing to stage. */
    static void caseStdlibC4() throws Exception {
        Path dir = caseDir("stdlib-c4");
        String puml = "@startuml\n!include <C4/C4_Context>\nAlice -> Bob : c4-styled\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("stdlib-c4", ref, ours, dir);
    }

    /** Stdlib sprite from ANOTHER library (tupadr3/font-awesome) rendered in
     *  a message: proves the breadth of the `all` scope beyond C4. */
    static void caseStdlibSprite() throws Exception {
        Path dir = caseDir("stdlib-sprite");
        String puml = "@startuml\n!include <tupadr3/font-awesome/server>\n"
                + "Alice -> Bob : <$server> deployed\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("stdlib-sprite", ref, ours, dir);
    }

    /** A text of 9000+ characters with a supplementary character (U+1D538)
     *  every 37 characters: the SVG crosses the UTF-8 encoder's chunk
     *  boundaries with a surrogate pair on several of them (TeaVM gave a
     *  pair split there back as two '?'). */
    static void caseLongSupplementaryText() throws Exception {
        Path dir = caseDir("long-supplementary-text");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 260; i++) text.append("word").append(i % 10).append(" \uD835\uDD38 lorem ipsum dolor ");
        String puml = "@startuml\nnote as N\n" + text + "\nend note\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("long-supplementary-text", ref, ours, dir);
    }

    /** Every language of the CLDR data the wasm compiles (pom.xml,
     *  java.util.Locale.available), and locales with a country whose names
     *  may differ from the language's (TeaVM keeps the language's data).
     *  English (en-US) is the pinned locale of every other case. */
    static final String[] LOCALES = {
        "af", "am", "ar", "as", "az", "be", "bg", "bn", "bs", "ca", "cs", "cy", "da", "de", "el",
        "es", "et", "eu", "fa", "fi", "fil", "fr", "ga", "gl", "gu", "he", "hi", "hr", "hu", "hy",
        "id", "is", "it", "ja", "jv", "ka", "kk", "km", "kn", "ko", "ky", "lo", "lt", "lv", "mk",
        "ml", "mn", "mr", "ms", "my", "nb", "ne", "nl", "or", "pa", "pl", "ps", "pt", "ro", "ru",
        "sd", "si", "sk", "sl", "so", "sq", "sr", "sv", "sw", "ta", "te", "th", "tk", "tr", "uk",
        "ur", "uz", "vi", "yue", "zh", "zu",
        "pt-BR", "pt-PT", "es-MX", "zh-TW", "fr-CA", "de-AT", "en-GB",
    };

    /** The day and month names of one locale, as the CLI gives them: a
     *  gantt chart in that language (day names, month names of the scale)
     *  under a %date title (long and short day and month names). */
    static void caseLocaleNames(String loc) throws Exception {
        Path dir = caseDir("locale-names-" + loc);
        String lg = loc.contains("-") ? loc.substring(0, loc.indexOf('-')) : loc;
        String ct = loc.contains("-") ? loc.substring(loc.indexOf('-') + 1) : "";
        String puml = "@startgantt\nlanguage " + lg + "\nprintscale daily\n"
                + "title %date(\"EEEE EEE d MMMM MMM yyyy\")\n"
                + "Project starts 2026-03-09\n[Review] requires 30 days\n@endgantt\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRenderLocale(dir, dir.resolve("case.puml"), lg, ct);
        byte[] ours = wasmRenderLocale(dir, loc);
        compare("locale-names-" + loc, ref, ours, dir);
    }

    /** ONE inclusion per stdlib library (each library of feature.embed.stdlib=all
     *  scope): proves each embedded lib preprocesses and renders
     *  byte-identically to the CLI. The entries come from each lib's puml.spm
     *  (a small real entry); the alias libs (awslib, bootstrap, material,
     *  material2, material7) resolve through the link= of their info.spm and
     *  are exercised with the target lib's entry. */
    static final String[][] STDLIB_LIBS = {
        {"adaml", "AdaML"}, {"archimate", "Archimate"},
        {"aws", "AI/AmazonLex/AmazonLex"},
        {"awslib", "AWSC4Integration"}, {"awslib10", "AWSCommon"},
        {"awslib14", "AWSC4Integration"}, {"awslib20", "AWSC4Integration"},
        {"azure", "AzureCommon"},
        {"bootstrap", "bootstrap"}, {"bootstrap1.12.1", "bootstrap"},
        {"bootstrap1.13.1", "bootstrap"},
        {"c4", "C4"}, {"classy", "core"}, {"classy-c4", "focusable-element"},
        {"cloudinsight", "ai"}, {"cloudogu", "dogus/cas"},
        {"domainstory", "domainStory"}, {"edgy", "edgy"},
        {"eip", "EIP-PlantUML"}, {"elastic", "apm/apm-sprite"},
        {"gcp", "GCPCommon"}, {"ibm", "IBMCommon"},
        {"k8s", "Common"}, {"kubernetes", "k8s-skinparam"},
        {"logos", "100tb"},
        {"material", "at"}, {"material2", "at"}, {"material2.1.19", "at"},
        {"material7", "AccountUser/AccountAlert"},
        {"material7.4.47", "AccountUser/AccountAlert"},
        {"office", "Clouds/azure"}, {"osa", "arrow/green/left/left"},
        {"osa2", "all"}, {"tupadr3", "common"},
    };
    /** adaml and domainstory embed lines reserved to class diagrams
     *  (`hide empty attributes`...): ANY probe including them is class-typed
     *  -> the CLI ref requires a dot. We point at the pinned NATIVE dot (same
     *  14.1.5 source as the embedded engine, see build-native.sh, built by the
     *  `make api` task) via -DGRAPHVIZ_DOT. */
    static final Set<String> STDLIB_CLASS_TYPED = Set.of("adaml", "domainstory");
    static void caseStdlibLib(String lib, String entry) throws Exception {
        Path dir = caseDir("stdlib-lib-" + lib);
        String puml = "@startuml\n!include <" + lib + "/" + entry + ">\n"
                + "Alice -> Bob\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        List<String> props = List.of();
        if (STDLIB_CLASS_TYPED.contains(lib)) {
            Path dot = ROOT.resolve("third-party/graphviz/native-bin/dot");
            if (!Files.isExecutable(dot))
                throw new IllegalStateException("stdlib-lib-" + lib
                        + ": native dot missing, run `sh third-party/graphviz/build-native.sh`");
            props = List.of("-DGRAPHVIZ_DOT=" + dot);
        }
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), props);
        byte[] ours = wasmRender(dir, "");
        compare("stdlib-lib-" + lib, ref, ours, dir);
    }

    /** `%filedate()`: reads the Defines variable `filedate` (mtime of the
     *  source file in file-mode CLI) - EMPTY in pipe mode, and empty on the
     *  wasm side too (in-memory source, no file): parity of emptiness, pinned
     *  so a regression (a date appearing on one side only) shows. */
    static void caseFiledate() throws Exception {
        Path dir = caseDir("filedate");
        String puml = "@startuml\nAlice -> Bob : d=[%filedate()]\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("filedate", ref, ours, dir);
    }

    /** Multi-site SEEDS: 3 `%random` in one message -> the rotation advances
     *  one notch per site (each site draws a distinct value from the list).
     *  Proven byte-identical with the default rotation on both sides. */
    static void caseSeedsMultiSite() throws Exception {
        Path dir = caseDir("seeds-multi");
        String puml = "@startuml\nAlice -> Bob : %random(1000) / %random(1000) / %random(1000)\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of());
        byte[] ours = wasmRender(dir, "");
        compare("seeds-multi", ref, ours, dir);
    }

    /** INLINE FONT: Creole markup `<font:Family>...</font>` (!= skinparam)
     *  with a user family (DejaVu Sans Condensed) on ONE text span. */
    static void caseFontInline() throws Exception {
        Path dir = caseDir("font-inline");
        Path[] ttfs = extractCondensed(dir);
        String puml = "@startuml\nAlice -> Bob : plain <font:DejaVu Sans Condensed>condensed span</font>\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        List<String> extraFonts = new ArrayList<>();
        StringBuilder fontsArg = new StringBuilder("fonts: (");
        for (Path t : ttfs) {
            extraFonts.add(t.toAbsolutePath().toString());
            fontsArg.append("read(\"/").append(rel(dir)).append("/").append(t.getFileName())
                    .append("\", encoding: none), ");
        }
        fontsArg.append(")");
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), extraFonts);
        byte[] ours = wasmRender(dir, fontsArg.toString());
        compare("font-inline", ref, ours, dir);
    }

    /** Reads a resource FROM the pristine jar (bundled themes, etc.). */
    static byte[] jarResource(String path) throws Exception {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(JAR)) {
            java.util.zip.ZipEntry e = zf.getEntry(path);
            if (e == null) throw new IOException("jar resource missing: " + path);
            try (InputStream in = zf.getInputStream(e)) { return in.readAllBytes(); }
        }
    }

    /** `!theme apitest`: the CLI reads puml-theme-apitest.puml from its cwd;
     *  the wasm receives the SAME bytes via the `themes` arg (key = bare name). */
    static void caseTheme() throws Exception {
        Path dir = caseDir("theme");
        String theme = "skinparam sequenceParticipantBackgroundColor #FFCC00\n"
                + "skinparam sequenceLifeLineBorderColor #DD0000\n"
                + "skinparam sequenceArrowColor #0044CC\n";
        Files.writeString(dir.resolve("puml-theme-apitest.puml"), theme);
        String puml = "@startuml\n!theme apitest\nAlice -> Bob : hello theme\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);

        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"apitest\": read(\"/" + rel(dir) + "/puml-theme-apitest.puml\", encoding: none))");
        compare("theme", ref, ours, dir);
    }

    /** `!include parts.iuml`: the CLI resolves the relative path from its cwd;
     *  the wasm receives the bytes via the `includes` arg (key = path as written). */
    static void caseInclude() throws Exception {
        Path dir = caseDir("include");
        String inc = "participant \"Alice\" as Alice #FFCC00\nparticipant \"Bob\" as Bob #CCE5FF\n";
        Files.writeString(dir.resolve("parts.iuml"), inc);
        String puml = "@startuml\n!include parts.iuml\nAlice -> Bob : hello include\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);

        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"parts.iuml\": read(\"/" + rel(dir) + "/parts.iuml\", encoding: none))");
        compare("include", ref, ours, dir);
    }

    /** `!import lib.zip`: on the 1.2026.6 CLI an EXISTING file gives a SILENT
     *  success (PathSystem.addImportFile = upstream no-op "Nothing right now",
     *  the archive does NOT feed the includes). Wasm parity: neutralized
     *  executeImport guard + the SFile overlay's exists() delta (a path
     *  provided via `resources:` exists). */
    static void caseImportZip() throws Exception {
        Path dir = caseDir("import-zip");
        java.io.ByteArrayOutputStream zbytes = new java.io.ByteArrayOutputStream();
        try (var zos = new java.util.zip.ZipOutputStream(zbytes)) {
            zos.putNextEntry(new java.util.zip.ZipEntry("lib/parts.iuml"));
            zos.write("participant Alice\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Files.write(dir.resolve("lib.zip"), zbytes.toByteArray());
        String puml = "@startuml\n!import lib.zip\nAlice -> Bob : import ok\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"lib.zip\": read(\"/" + rel(dir) + "/lib.zip\", encoding: none))");
        compare("import-zip", ref, ours, dir);
    }

    /** `!import` of a MISSING path: same "Cannot import" banner on both
     *  sides (the CLI hits exists()==false, the wasm too - no bytes provided).
     *  Pins the refusal parity. */
    static void caseImportMissing() throws Exception {
        Path dir = caseDir("import-missing");
        String puml = "@startuml\n!import missing.zip\nAlice -> Bob : never\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), List.of(), lang, country, true);
        byte[] ours = wasmRender(dir, "");
        compare("import-missing", ref, ours, dir);
    }

    /** OpenType-CFF (OTTO) user fonts: the JDK metrics chain is reproduced
     *  for CFF faces (advances = FreeType cff driver linearHoriAdvance summed
     *  in float, verticals = units*x_scale/2^22 with FT_DivFix-rounded
     *  x_scale, leading = hhea.lineGap through the strike). Nimbus Sans
     *  fixture (pinned Ubuntu deb). BOLD title: the Bold face is provided
     *  (synthesizing missing styles stays outside the contract). */
    static void caseFontsOtf() throws Exception {
        Path dir = caseDir("fonts-otf");
        Path[] otfs = extractUrwNimbus(dir);
        String puml = "@startuml\nskinparam defaultFontName Nimbus Sans\n"
                + "title Nimbus metrics\nAlice -> Bob : hello opentype\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        List<String> extraFonts = new ArrayList<>();
        StringBuilder fontsArg = new StringBuilder("fonts: (");
        for (Path t : otfs) {
            extraFonts.add(t.toAbsolutePath().toString());
            fontsArg.append("read(\"/").append(rel(dir)).append("/").append(t.getFileName())
                    .append("\", encoding: none), ");
        }
        fontsArg.append(")");
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), extraFonts);
        byte[] ours = wasmRender(dir, fontsArg.toString());
        compare("fonts-otf", ref, ours, dir);
    }

    /** json-012: CRASH parity proven (DIV-019 v2). Both sides render the
     *  SAME "has crashed" panel; the IOException -> TransformerException ->
     *  SAXException error line is aligned byte for byte (Transformer shim +
     *  classlib Throwable(cause) fix). The comparison only masks what is
     *  environmental by nature: the runtime block (JVM vs wasm) and the stack
     *  frames. The QUOTE is aligned since the shuffle->SeedSource pin
     *  (PatchRandomCalls rule 2). EVERYTHING else must match line by line. */
    static void caseCrashParity() throws Exception {
        Path dir = caseDir("crash-parity");
        Files.copy(Path.of("tests/corpus/json/json-012.puml"), dir.resolve("case.puml"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), List.of(), lang, country, true);
        byte[] ours = wasmRender(dir, "");
        Files.write(dir.resolve("ref.svg"), ref);
        Files.write(dir.resolve("ours.svg"), ours);
        List<String> a = crashTextLines(ref);
        List<String> b = crashTextLines(ours);
        tally(a.equals(b));
        if (a.equals(b)) {
            System.out.println("[api-cases] crash-parity: PANEL ALIGNED (" + a.size()
                    + " lines compared, quote included, env/stack excluded)");
        } else {
            System.err.println("[api-cases] crash-parity: DIVERGES - see " + dir);
            for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
                String x = i < a.size() ? a.get(i) : "<absent>";
                String y = i < b.size() ? b.get(i) : "<absent>";
                if (!x.equals(y)) { System.err.println("  ref  : " + x + "\n  ours : " + y); break; }
            }
        }
    }

    /** The panel's <text> lines, minus the zones environmental by nature:
     *  quote (2nd line), runtime lines, stack frames. */
    static List<String> crashTextLines(byte[] svg) {
        String s2 = new String(svg, java.nio.charset.StandardCharsets.UTF_8);
        var m = java.util.regex.Pattern.compile(">([^<>]+)</text>").matcher(s2);
        List<String> out = new ArrayList<>();
        int idx = 0;
        while (m.find()) {
            String t = m.group(1);
            int i = idx++;
            // (quote NOT masked since the shuffle->SeedSource pin: same
            // shuffle on both sides at an instance's 1st render; NB: the
            // quote list is upstream static state, a 2nd crash in the SAME
            // wasm instance would pop the next quote.)
            if (t.startsWith("Java Runtime: ") || t.startsWith("JVM: ")
                    || t.startsWith("Runtime: ")) continue;           // runtime block
            if (t.contains(".java:")) continue;                       // stack frames
            if (t.equals("&#160;&#160;")) continue;                   // stack spacer
            out.add(t);
        }
        return out;
    }

    /** One parity smoke per newly wired diagram TYPE (factories-100 work):
     *  a minimal source that renders a REAL diagram of the type on the CLI
     *  (calibrated against the pinned jar), byte-compared through the API.
     *  sudoku goes through the pinned SeedSource rotation on both sides. */
    static final String[][] FACTORY_SMOKES = {
        {"board", "@startboard\ntitle t\n* root\n** a\n** b\n@endboard\n"},
        {"bpm", "@startbpm\n:hello;\n@endbpm\n"},
        {"git", "@startgit\n* e1345f4 first\n* 2b4a5c3 second\n@endgit\n"},
        {"files", "@startfiles\n/etc/passwd\n/usr/bin/sh\n@endfiles\n"},
        {"hcl", "@starthcl\nresource \"aws\" \"x\" {\n  name = \"y\"\n}\n@endhcl\n"},
        {"sudoku", "@startuml\nsudoku 42\n@enduml\n"},
        {"stdlib-listing", "@startuml\nstdlib\n@enduml\n"},
        {"listsprites", "@startuml\nlistsprites\n@enduml\n"},
        {"donors", "@startuml\ndonors\n@enduml\n"},
        {"skinparameters", "@startuml\nskinparameters\n@enduml\n"},
        {"welcome-empty", "@startuml\n@enduml\n"},
        {"charlie", "@startuml\ncharlie\n@enduml\n"},
        {"definition", "@startdef\nx=1\n@enddef\n"},
        {"dot", "@startdot\ndigraph G {\na -> b;\n}\n@enddot\n"},
        {"license", "@startuml\nlicense\n@enduml\n"},
        {"math", "@startmath\nf(x)=sqrt(x^2/2)\n@endmath\n"},
        {"latex", "@startlatex\n\\sum_{i=0}^{n} x_i\n@endlatex\n"},
        {"packetdiag", "@startpacketdiag\n0-7: Source\n8-15: Dest\n@endpacketdiag\n"},
        {"crash", "@startcrash\nsomething\n@endcrash\n"},
        // flow: tilesBoxes (FlowDiagram) and positions (golem.TilesField) are
        // IDENTITY-keyed Map<Tile,...>; PatchFlowOrder turns them into
        // LinkedHashMap (insertion order) on BOTH sides -> BYTE-IDENTICAL
        // (before: sorted compare). rip: BYTE-IDENTICAL since the JDK libjpeg
        // decoder (OpenJDK libjavajpeg tree) + the RGB branch of writePngJdk.
        {"flow", "@startflow\na \"start\"\nb \"step one\"\nc \"step two\"\nd \"step three\"\ne \"end\"\n@endflow\n"},
        {"rip", "@startuml\njean canouet\n@enduml\n"},
        // egg: PSystemEggFactory tests each line against encrypted secrets
        // (SentenceDecoder). The author's REAL secret is not brute-forcible,
        // but fromSecretSentence is an INVERTIBLE base-26 encoding: we FORGE a
        // sentence triggering the egg on a chosen readable text
        // ("plantuml easter egg!!"), identical on both sides (same egg code).
        // Proves the egg path parity (see EggForge).
        {"egg", "@startuml\ncfjcqtxbopggutmgghltijikemnkyqfuyxwc\n@enduml\n"},
        // path: the regex matches but NO known value renders on the CLI
        // (welcome on both sides); the refusal parity is pinned.
        {"path-refused", "@startuml\npath 0000\n@enduml\n"},
        // apple2: bare line (PSystemAppleTwoFactory) -> text
        // PlainStringsDiagram + version/apple2.png image. The WebP/VP8 is
        // PRE-DECODED at build (VersionImagesGenerator.decodeApple2ViaJar) and
        // served by the embed path (shadow getApple2Image -> getImage),
        // bytes == CLI.
        {"apple2", "@startuml\napple II\n@enduml\n"},
        // dedication: PLAINTEXT registry in Dedications (simple sentences);
        // the VERBATIM embedded WebP image is decoded at runtime by the jar's
        // webp (SFile overlay direct path + ImageInputStream shim).
        {"dedication", "@startuml\nWrite your own dedication!\n@enduml\n"},
        // ditaa: third-party ASCII-art engine (ascii2image) - the output is
        // PNG even under -tsvg (these two cases pin THAT parity, the ditaa
        // corpus matrix only covers png/atxt). Pipeline: BufferedImage shim
        // .createGraphics -> RasterGraphics2D; blurred shadows MlibConvMxN;
        // FontMeasurer text fm=OFF (grid-fitted advances, x.5 sizes).
        {"ditaa", "@startditaa\n+--------+   +-------+\n|        |   |       |\n|  User  +---+ ditaa |\n|        |   |{d}    |\n+--------+   +-------+\n@endditaa\n"},
        // Options header (-E round-corners) + colored cell cGRE.
        {"ditaa-opts", "@startditaa -E --round-corners\n/----+----\\\n| A  | B  |\n+----+----+\n| eb |cGRE|\n\\----+----/\n@endditaa\n"},
        // inline math (<math>/<latex> creole): vendored jlatexmath renders
        // the TeX icon as RASTER (math-inline work: anti-reflection overlays
        // from jlatexmath-1.0.7, pre-baked DOMs, Font.createFont ->
        // FreeType-created fonts [96,160) + autofit, isDefaultIgnorable,
        // EmbedFormat.matchesUg for the LimitFinder canvas). The math corpus
        // covers png+svg; this smoke pins the API PATH (render-puml).
        {"math-inline", "@startuml\n:<math>x^2+sqrt(2)</math>;\nnote right : <latex>\\frac{a}{b}</latex>\n@enduml\n"},
    };
    static void caseFactorySmoke(String name, String source) throws Exception {
        Path dir = caseDir("factory-" + name);
        Files.writeString(dir.resolve("case.puml"), source);
        List<String> props = List.of();
        if (name.equals("dot")) {
            // @startdot: the reference needs a dot binary; the pinned native
            // build (same 14.1.5 source as the embedded engine) is the truth.
            Path dot = ROOT.resolve("third-party/graphviz/native-bin/dot");
            if (!Files.isExecutable(dot))
                throw new IllegalStateException("factory-dot: native dot missing, run `sh third-party/graphviz/build-native.sh`");
            props = List.of("-DGRAPHVIZ_DOT=" + dot);
        }
        // path-refused: the CLI renders its banner and exits 200.
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), props, List.of(), lang, country,
                name.equals("path-refused"));
        byte[] ours = wasmRender(dir, "");
        compare("factory-" + name, ref, ours, dir);
    }

    /** `help themes`: upstream help diagram (HelpFactory, kept under
     *  facMisc); the theme list comes from ThemeUtils, served on the wasm
     *  side by the embedded list (embed.themes axis). */
    static void caseHelpThemes() throws Exception {
        Path dir = caseDir("help-themes");
        String puml = "@startuml\nhelp themes\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "");
        compare("help-themes", ref, ours, dir);
    }

    /** `!include http://...` WITHOUT bytes provided in resources: refusal on
     *  both sides (no network under WASI; the CLI's LEGACY profile refuses the
     *  URL too). Pinned so the refusal banner stays byte-aligned (EaterInclude
     *  "Cannot open URL" delta). URL 127.0.0.1:9: never reachable, no network
     *  dependency in the harness. */
    static void caseIncludeUrlRefused() throws Exception {
        Path dir = caseDir("include-url-refused");
        String puml = "@startuml\n!include http://127.0.0.1:9/x.puml\n"
                + "Alice -> Bob\nAlice -> Bob : x\nAlice -> Bob : y\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), List.of(), lang, country, true);
        byte[] ours = wasmRender(dir, "");
        compare("include-url-refused", ref, ours, dir);
    }

    /** Clock pin WITH a TIME component: date: accepts a full ISO Instant;
     *  the CLI wrapper parses the same forms (mirror parseIsoToMs).
     *  `%date("HH:mm:ss")` proves both sides interpret the epoch in UTC (no
     *  "system" timezone offset). */
    static void caseDateTime() throws Exception {
        Path dir = caseDir("date-time");
        String puml = "@startuml\ntitle %date(\"yyyy-MM-dd HH:mm:ss\")\nAlice -> Bob\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        String iso = "2002-02-08T13:30:45Z";
        byte[] ref = cliRender(dir, dir.resolve("case.puml"),
                List.of("-Dplantuml.now=" + iso));
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, date: \"" + iso + "\", locale: \""
                + locale + "\"))) <bytes>\n");
        byte[] ours = typstQuery(typ, null);
        compare("date-time", ref, ours, dir);
    }

    /** Included resource WITH its own @startuml/@enduml wrapper: the CLI runs
     *  it through DiagramDetector (extractFromFile) which keeps only the
     *  block's inside; the wasm dispatch applies the same extraction
     *  (PathSystem shadow, embed-stdlib-strip delta). Pinned so any drift of
     *  the extraction (wrapper served raw, or out-of-block content kept)
     *  shows. */
    static void caseIncludeWrapped() throws Exception {
        Path dir = caseDir("include-wrapped");
        String inc = "ignored preamble\n@startuml\nparticipant \"Alice\" as Alice #C0FFEE\n@enduml\ntrailing junk\n";
        Files.writeString(dir.resolve("wrapped.iuml"), inc);
        String puml = "@startuml\n!include wrapped.iuml\nAlice -> Bob : wrapped include\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);

        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"wrapped.iuml\": read(\"/" + rel(dir) + "/wrapped.iuml\", encoding: none))");
        compare("include-wrapped", ref, ours, dir);
    }

    /** `%random(N)` with no seeds provided: BOTH sides use SeedSource's
     *  default rotation (wasm jar rewritten by PatchRandomCalls --in-place,
     *  CLI by --overlay). Proves the default pin parity. */
    static void caseSeedsDefault() throws Exception {
        Path dir = caseDir("seeds-default");
        String puml = "@startuml\nAlice -> Bob : roll %random(100)\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of());
        byte[] ours = wasmRender(dir, "");
        compare("seeds-default", ref, ours, dir);
    }

    /** `%random(N)` with EXPLICIT seeds: the wasm random-seeds arg <=>
     *  -Dplantuml.tim.random.seeds on the CLI (read by the wrapper). */
    static void caseSeedsCustom() throws Exception {
        Path dir = caseDir("seeds-custom");
        String puml = "@startuml\nAlice -> Bob : roll %random(100) / %random(100)\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"),
                List.of("-Dplantuml.tim.random.seeds=777,12345"));
        byte[] ours = wasmRender(dir, "random-seeds: (777, 12345)");
        compare("seeds-custom", ref, ours, dir);
    }

    /** `skinparam defaultFontName DejaVu Sans Condensed`: family NOT embedded
     *  in the wasm - proves the user font ACTS. The 4 Condensed faces
     *  (extracted from the pinned fonts-dejavu-extra .deb, build-tools/dl/
     *  cache) are provided: to the CLI via --font (wrapper registerFont), to
     *  the wasm via the `fonts` arg (family+style auto-detected). Bold title +
     *  italic message -> exercises style detection. */
    static void caseFonts() throws Exception {
        Path dir = caseDir("fonts");
        Path[] ttfs = extractCondensed(dir);
        String puml = "@startuml\nskinparam defaultFontName DejaVu Sans Condensed\n"
                + "title Condensed metrics\nAlice -> Bob : <i>hello condensed</i>\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);

        List<String> extraFonts = new ArrayList<>();
        StringBuilder fontsArg = new StringBuilder("fonts: (");
        for (Path t : ttfs) {
            extraFonts.add(t.toAbsolutePath().toString());
            fontsArg.append("read(\"/").append(rel(dir)).append("/").append(t.getFileName())
                    .append("\", encoding: none), ");
        }
        fontsArg.append(")");
        byte[] ref = cliRender(dir, dir.resolve("case.puml"), List.of(), extraFonts);
        byte[] ours = wasmRender(dir, fontsArg.toString());
        compare("fonts", ref, ours, dir);
    }

    /** `<img:photo.jpg>` with a REAL JPEG: byte-identical since the JDK's
     *  libjpeg decoder (fixture generated on the fly by the harness's ImageIO:
     *  same bytes for both sides). embed.images axis. */
    static void caseImgJpeg() throws Exception {
        Path dir = caseDir("img-jpeg");
        final java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(
                24, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 16; y++)
            for (int x = 0; x < 24; x++)
                bi.setRGB(x, y, ((x * 10) << 16) | ((y * 14) << 8) | 0x40);
        javax.imageio.ImageIO.write(bi, "jpg", dir.resolve("photo.jpg").toFile());
        String puml = "@startuml\nAlice -> Bob : <img:photo.jpg>\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"photo.jpg\": read(\"/" + rel(dir)
                + "/photo.jpg\", encoding: none))");
        compare("img-jpeg", ref, ours, dir);
    }

    /** SAME image provided as a resource, but rendered as PDF: the
     *  embed.images axis goes through the OpenPDF raster embed (BufferedImage
     *  -> FlateDecode XObject). Proves the resource-insertion mechanism ALSO
     *  carries PDF (the CLI decodes the JPEG and re-embeds it as RGB
     *  FlateDecode, same as the wasm). */
    static void caseImgJpegPdf() throws Exception {
        Path dir = caseDir("img-jpeg-pdf");
        final java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(
                24, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 16; y++)
            for (int x = 0; x < 24; x++)
                bi.setRGB(x, y, ((x * 10) << 16) | ((y * 14) << 8) | 0x40);
        javax.imageio.ImageIO.write(bi, "jpg", dir.resolve("photo.jpg").toFile());
        String puml = "@startuml\nAlice -> Bob : <img:photo.jpg>\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRenderPdf(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "format: \"pdf\", resources: (\"photo.jpg\": read(\"/" + rel(dir)
                + "/photo.jpg\", encoding: none))");
        compare("img-jpeg-pdf", ref, ours, dir);
    }

    /** STRUCTURALLY malformed JPEG: clean refusal on both sides (the shim
     *  pre-validates the marker walk and returns -1 instead of trapping, IJG's
     *  error_exit being unable to unwind without longjmp/EH). */
    static void caseImgJpegBad() throws Exception {
        Path dir = caseDir("img-jpeg-bad");
        final byte[] bad = new byte[64];
        bad[0] = (byte) 0xFF; bad[1] = (byte) 0xD8; bad[2] = (byte) 0xFF; bad[3] = (byte) 0xE0;
        for (int i = 4; i < bad.length; i++) bad[i] = (byte) 0xA5;   // garbage segment
        Files.write(dir.resolve("photo.jpg"), bad);
        String puml = "@startuml\nAlice -> Bob : <img:photo.jpg>\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRender(dir, dir.resolve("case.puml"));
        byte[] ours = wasmRender(dir, "resources: (\"photo.jpg\": read(\"/" + rel(dir)
                + "/photo.jpg\", encoding: none))");
        compare("img-jpeg-bad", ref, ours, dir);
    }

    /** fonts-otf as PNG: proves the RASTER path of CFF faces (FreeType cff
     *  driver + Adobe hinter) on top of the SVG metrics. Same fixture, same
     *  source, png format on both sides. */
    static void caseFontsOtfPng() throws Exception {
        Path dir = caseDir("fonts-otf-png");
        formatCase("fonts-otf-png", dir, "@startuml\nskinparam defaultFontName Nimbus Sans\n"
                + "title Nimbus metrics\nAlice -> Bob : hello opentype\n@enduml\n",
                "png", extractUrwNimbus(dir));
    }

    /** CFF faces under a scale: with `dpi` or `scale`, PlantUML draws the
     *  text of a raster as glyph OUTLINES (DriverTextAsPathG2d), and a CFF
     *  outline is made of cubic Beziers. Lost text before the outlines
     *  carried cubics. */
    static void caseFontsOtfPngDpi() throws Exception {
        Path dir = caseDir("fonts-otf-png-dpi");
        formatCase("fonts-otf-png-dpi", dir, "@startuml\nskinparam defaultFontName Nimbus Sans\n"
                + "skinparam dpi 192\nAlice -> Bob : hello opentype\n@enduml\n",
                "png", extractUrwNimbus(dir));
    }

    static void caseFontsOtfPngScale() throws Exception {
        Path dir = caseDir("fonts-otf-png-scale");
        formatCase("fonts-otf-png-scale", dir, "@startuml\nscale 1.5\nskinparam defaultFontName Nimbus Sans\n"
                + "Alice -> Bob : hello opentype\n@enduml\n",
                "png", extractUrwNimbus(dir));
    }

    /** EPS writes text as glyph outlines too (DriverTextEps). */
    static void caseFontsOtfEps() throws Exception {
        Path dir = caseDir("fonts-otf-eps");
        formatCase("fonts-otf-eps", dir, "@startuml\nskinparam defaultFontName Nimbus Sans\n"
                + "Alice -> Bob : hello opentype\n@enduml\n",
                "eps", extractUrwNimbus(dir));
    }

    /** The circled class letters are glyph outlines in an SVG
     *  (DriverCenteredCharacterSvg). */
    static void caseFontsOtfCircledSvg() throws Exception {
        Path dir = caseDir("fonts-otf-circled-svg");
        formatCase("fonts-otf-circled-svg", dir, "@startuml\nskinparam defaultFontName Nimbus Sans\n"
                + "class Order\nenum State\nOrder --> State\n@enduml\n",
                "svg", extractUrwNimbus(dir));
    }

    /** Large glyphs: a complex glyph this size fills the gray rasterizer's
     *  cell pool (ftgrays.c), which upstream recovers from with a longjmp.
     *  Rendered forever before the pool took cells from the heap. */
    static void caseGlyphLargePng() throws Exception {
        Path dir = caseDir("glyph-large-png");
        formatCase("glyph-large-png", dir, "@startuml\nskinparam defaultFontSize 220\n"
                + "rectangle \"W@\"\n@enduml\n", "png", new Path[0]);
    }

    /** `listfonts` lists the families of the `fonts` argument, as the CLI
     *  lists a registered font with the installed ones. */
    static void caseFontsListed() throws Exception {
        Path dir = caseDir("fonts-listed");
        formatCase("fonts-listed", dir, "@startuml\nlistfonts\n@enduml\n", "svg", extractUrwNimbus(dir));
    }

    /** The same list drawn by PlantUML: each sample in its own family, a
     *  family without Latin glyphs (Noto Emoji) included. */
    static void caseFontsListedPng() throws Exception {
        Path dir = caseDir("fonts-listed-png");
        formatCase("fonts-listed-png", dir, "@startuml\nlistfonts\n@enduml\n", "png", extractUrwNimbus(dir));
    }

    /** One source rendered by the CLI (-t<format>) and by the module, with
     *  the extra font files on both sides, compared byte for byte. */
    static void formatCase(String name, Path dir, String puml, String format, Path[] fonts)
            throws Exception {
        Files.writeString(dir.resolve("case.puml"), puml);
        // The pinned native dot (built by the `make api` task) for the
        // diagram types the CLI lays out with Graphviz.
        Path dot = ROOT.resolve("third-party/graphviz/native-bin/dot");
        if (!Files.isExecutable(dot))
            throw new IllegalStateException(name + ": native dot missing, run `sh third-party/graphviz/build-native.sh`");
        List<String> cmd = new ArrayList<>(List.of(
                "java", "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig=" + ROOT.resolve(".cache/build/jdk-fontconfig.materialized.properties"),
                "-Dplantuml.now=" + testDate,
                "-Duser.language=" + lang, "-Duser.country=" + country,
                "-DGRAPHVIZ_DOT=" + dot,
                "-cp", ROOT.resolve("build-tools/cli-overlay") + ":" + ROOT.resolve("build-tools/wrapper-classes") + ":" + JAR,
                "PlantumlFontWrapper"));
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            cmd.add("--font"); cmd.add(ROOT.resolve("tests/fonts/" + f).toString());
        }
        for (Path t : fonts) { cmd.add("--font"); cmd.add(t.toAbsolutePath().toString()); }
        cmd.addAll(List.of("-t" + format, "-charset", "UTF-8", "-pipe"));
        byte[] ref = exec(cmd, dir, Files.readAllBytes(dir.resolve("case.puml")),
                "FONTCONFIG_FILE=" + ROOT.resolve("tests/fonts.conf"));
        StringBuilder fontsArg = new StringBuilder();
        if (fonts.length > 0) {
            fontsArg.append(", fonts: (");
            for (Path t : fonts)
                fontsArg.append("read(\"/").append(rel(dir)).append("/").append(t.getFileName())
                        .append("\", encoding: none), ");
            fontsArg.append(")");
        }
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, date: \"" + testDate + "\", locale: \""
                + locale + "\", format: \"" + format + "\"" + fontsArg + "))) <bytes>\n");
        byte[] ours = typstQuery(typ, null);
        compare(name, ref, ours, dir);
    }

    /** OpenType-CFF faces (Nimbus Sans Regular+Bold) from the sha256-PINNED
     *  Ubuntu fonts-urw-base35 package, fetched into build-tools/dl (cache),
     *  same mechanics as the DejaVu .deb. */
    static final String URW_DEB = "fonts-urw-base35_20200910-8_all.deb";
    static final String URW_SHA = "46e75490faa7fd6fddbc8df234d14e0f7b60ea5e98563227a24d6bf5e5008647";
    static Path[] extractUrwNimbus(Path dir) throws Exception {
        String[] names = {"NimbusSans-Regular.otf", "NimbusSans-Bold.otf"};
        Path[] out = new Path[names.length];
        boolean all = true;
        for (int i = 0; i < names.length; i++) {
            out[i] = dir.resolve(names[i]);
            all &= Files.exists(out[i]);
        }
        if (all) return out;
        Path deb = pinnedDeb("http://archive.ubuntu.com/ubuntu/pool/main/f/fonts-urw-base35/", URW_DEB, URW_SHA);
        Path tmp = Files.createTempDirectory("urw");
        exec(List.of("ar", "x", deb.toAbsolutePath().toString()), tmp, null);
        exec(List.of("sh", "-c", "tar xf data.tar.*"), tmp, null);
        try (var s2 = Files.walk(tmp)) {
            for (Path p : (Iterable<Path>) s2::iterator) {
                String n = p.getFileName().toString();
                for (int i = 0; i < names.length; i++)
                    if (n.equals(names[i])) Files.copy(p, out[i],
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        for (Path p : out)
            if (!Files.exists(p)) throw new IOException("OTF face not extracted: " + p);
        return out;
    }

    /** The fonts-dejavu-extra package of build-tools/FetchFonts.java, which
     *  the build fetches; a case fetches it again when it is missing. */
    static final String DEJAVU_EXTRA_DEB = "fonts-dejavu-extra_2.37-8_all.deb";
    static final String DEJAVU_EXTRA_SHA = "5502e5ccc416683e5251dc105b37be31158bc2e02133221e56524ea2a8e426fe";

    /** A sha256-pinned .deb in build-tools/dl/, fetched when it is missing.
     *  The cases run in parallel and several need the same package: one
     *  fetches it while the others wait, into a temporary file that is
     *  checked before it takes the final name, so no case reads a partial
     *  download. A file already there is checked too. */
    static synchronized Path pinnedDeb(String base, String name, String sha256) throws Exception {
        Path dl = Files.createDirectories(Path.of("build-tools/dl"));
        Path deb = dl.resolve(name);
        if (Files.exists(deb)) {
            String got = sha256Hex(Files.readAllBytes(deb));
            if (got.equals(sha256)) return deb;
            throw new IOException(deb + ": sha256 " + got + ", expected " + sha256 + " (delete it to fetch it again)");
        }
        Path part = Files.createTempFile(dl, name, ".part");
        try {
            try (InputStream in = java.net.URI.create(base + name).toURL().openStream()) {
                Files.copy(in, part, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            String got = sha256Hex(Files.readAllBytes(part));
            if (!got.equals(sha256)) throw new IOException(base + name + ": sha256 " + got + ", expected " + sha256);
            Files.move(part, deb, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part);
        }
        return deb;
    }

    static String sha256Hex(byte[] data) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(data)) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** Extracts the 4 DejaVu Sans Condensed faces from the fonts-dejavu-extra
     *  .deb (build-tools/dl cache, refetched as needed) into the case folder. */
    static Path[] extractCondensed(Path dir) throws Exception {
        String[] names = {"DejaVuSansCondensed.ttf", "DejaVuSansCondensed-Bold.ttf",
                "DejaVuSansCondensed-Oblique.ttf", "DejaVuSansCondensed-BoldOblique.ttf"};
        Path[] out = new Path[names.length];
        boolean all = true;
        for (int i = 0; i < names.length; i++) {
            out[i] = dir.resolve(names[i]);
            all &= Files.exists(out[i]);
        }
        if (all) return out;
        Path deb = pinnedDeb("http://archive.ubuntu.com/ubuntu/pool/main/f/fonts-dejavu/",
                DEJAVU_EXTRA_DEB, DEJAVU_EXTRA_SHA);
        Path tmp = Files.createTempDirectory("condensed");
        exec(List.of("ar", "x", deb.toAbsolutePath().toString()), tmp, null);
        // data.tar.<xz|zst|gz> depending on the .deb's era - glob via sh.
        exec(List.of("sh", "-c", "tar xf data.tar.*"), tmp, null);
        try (var s = Files.walk(tmp)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                for (int i = 0; i < names.length; i++)
                    if (n.equals(names[i])) Files.copy(p, out[i],
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        for (Path p : out)
            if (!Files.exists(p)) throw new IOException("condensed face not extracted: " + p);
        return out;
    }

    // --- engines -----------------------------------------------------------

    /** PLANTUML_LIMIT_SIZE raster cap: the dedicated limit-size argument was
     *  REMOVED from render-puml, the cap goes through the `env:` dict (read at
     *  the same sites as the CLI process's environment, see env-pin). PNG
     *  format (only raster is capped: EmptyImageBuilder crops the canvas); the
     *  diagram far exceeds 120 px -> BOTH outputs must be cropped
     *  byte-identically. */
    static void caseLimitSize() throws Exception {
        Path dir = caseDir("limit-size");
        String puml = "@startuml\nAlice -> Bob : a message that stretches the canvas well beyond the cap\n"
                + "Bob --> Alice : and a long reply keeping the diagram wide\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);

        List<String> cmd = new ArrayList<>(List.of(
                "java", "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig=" + ROOT.resolve(".cache/build/jdk-fontconfig.materialized.properties"),
                "-Dplantuml.now=" + testDate,
                "-Duser.language=" + lang, "-Duser.country=" + country,
                "-cp", ROOT.resolve("build-tools/cli-overlay") + ":" + ROOT.resolve("build-tools/wrapper-classes") + ":" + JAR,
                "PlantumlFontWrapper"));
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            cmd.add("--font"); cmd.add(ROOT.resolve("tests/fonts/" + f).toString());
        }
        cmd.addAll(List.of("-tpng", "-charset", "UTF-8", "-pipe"));
        byte[] ref = exec(cmd, dir, Files.readAllBytes(dir.resolve("case.puml")),
                "FONTCONFIG_FILE=" + ROOT.resolve("tests/fonts.conf"),
                "PLANTUML_LIMIT_SIZE=120");

        Path typ = dir.resolve("case.typ");
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: \"" + locale
                + "\", format: \"png\", env: (\"PLANTUML_LIMIT_SIZE\": \"120\")))) <bytes>\n");
        byte[] json = exec(List.of("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", WASM_INPUT,
                "--in", typ.toString(), values("<bytes>")), null, null);
        byte[] ours = decodeJsonBytes(json);
        compare("limit-size", ref, ours, dir);
    }

    /** Pristine CLI + gen_refs pins (fontconfig/date/locale/TZ), cwd = the case folder. */
    static byte[] cliRender(Path caseDir, Path puml) throws Exception {
        return cliRender(caseDir, puml, List.of());
    }

    static byte[] cliRender(Path caseDir, Path puml, List<String> extraProps) throws Exception {
        return cliRender(caseDir, puml, extraProps, List.of());
    }

    static byte[] cliRender(Path caseDir, Path puml, List<String> extraProps, List<String> extraFonts)
            throws Exception {
        return cliRender(caseDir, puml, extraProps, extraFonts, lang, country);
    }

    static byte[] cliRender(Path caseDir, Path puml, List<String> extraProps, List<String> extraFonts,
            String lg, String ct) throws Exception {
        return cliRender(caseDir, puml, extraProps, extraFonts, lg, ct, false);
    }

    static byte[] cliRender(Path caseDir, Path puml, List<String> extraProps, List<String> extraFonts,
            String lg, String ct, boolean allowErrorExit) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(
                "java", "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig=" + ROOT.resolve(".cache/build/jdk-fontconfig.materialized.properties"),
                "-Dplantuml.now=" + testDate,
                "-Duser.language=" + lg, "-Duser.country=" + ct));
        cmd.addAll(extraProps);
        cmd.addAll(List.of(
                "-cp", ROOT.resolve("build-tools/cli-overlay") + ":" + ROOT.resolve("build-tools/wrapper-classes") + ":" + JAR,
                "PlantumlFontWrapper"));
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            cmd.add("--font"); cmd.add(ROOT.resolve("tests/fonts/" + f).toString());
        }
        // The case's ADDITIONAL fonts (parity with the wasm `fonts` arg):
        // registered AFTER the base faces (an already-registered family keeps
        // being served by the base face - same rule as the wasm).
        for (String f : extraFonts) { cmd.add("--font"); cmd.add(f); }
        cmd.addAll(List.of("-tsvg", "-charset", "UTF-8", "-pipe"));
        return exec(cmd, caseDir, Files.readAllBytes(puml), allowErrorExit,
                "FONTCONFIG_FILE=" + ROOT.resolve("tests/fonts.conf"));
    }

    /** Like cliRender but as -tpdf. The cli-overlay carries the
     *  pdf-determinism pins (version/date/id), so the PDF ref is reproducible. */
    static byte[] cliRenderPdf(Path caseDir, Path puml) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(
                "java", "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig=" + ROOT.resolve(".cache/build/jdk-fontconfig.materialized.properties"),
                "-Dplantuml.now=" + testDate,
                "-Duser.language=" + lang, "-Duser.country=" + country,
                "-cp", ROOT.resolve("build-tools/cli-overlay") + ":" + ROOT.resolve("build-tools/wrapper-classes") + ":" + JAR,
                "PlantumlFontWrapper"));
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            cmd.add("--font"); cmd.add(ROOT.resolve("tests/fonts/" + f).toString());
        }
        cmd.addAll(List.of("-tpdf", "-charset", "UTF-8", "-pipe"));
        return exec(cmd, caseDir, Files.readAllBytes(puml), false,
                "FONTCONFIG_FILE=" + ROOT.resolve("tests/fonts.conf"));
    }

    /** render-puml via typst eval (same date/locale pins as gen_ours).
     *  extraArg: additional named arguments (may be empty). */
    static byte[] wasmRender(Path caseDir, String extraArg) throws Exception {
        return wasmRender(caseDir, extraArg, locale);
    }

    static byte[] wasmRender(Path caseDir, String extraArg, String loc) throws Exception {
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        String extra = extraArg.isEmpty() ? "" : ", " + extraArg;
        Path typ = caseDir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(caseDir) + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: \"" + loc + "\""
                + extra + "))) <bytes>\n");
        byte[] json = exec(List.of("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", WASM_INPUT,
                "--in", typ.toString(), values("<bytes>")), null, null);
        return decodeJsonBytes(json);
    }

    /** A render the module must refuse (render returns 1): Typst stops with
     *  the module's message. Returns Typst's error output, or null when the
     *  render succeeded. */
    static String wasmFailure(Path caseDir, String extraArg) throws Exception {
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        String extra = extraArg.isEmpty() ? "" : ", " + extraArg;
        Path typ = caseDir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(caseDir) + "/case.puml\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: \"" + locale + "\""
                + extra + "))) <bytes>\n");
        return typstFailure(typ);
    }

    /** Runs `typst eval` on a document whose render must fail: Typst's
     *  error output, or null when it succeeded. */
    static String typstFailure(Path typ) throws Exception {
        Process p = new ProcessBuilder("typst", "eval", "--root", ROOT.toString(),
                "--font-path", ROOT.resolve("tests/fonts").toString(), "--input", WASM_INPUT,
                "--in", typ.toString(), values("<bytes>")).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return p.waitFor() == 0 ? null : out;
    }

    /** The Typst expression listing the values of the metadata labelled
     *  `label` (what `typst query <label> --field value` printed). */
    static String values(String label) { return "query(" + label + ").map(it => it.value)"; }

    /** JSON `[[60,63,...]]` (typst eval, metadata byte array) -> byte[]. */
    static byte[] decodeJsonBytes(byte[] json) {
        String s = new String(json, StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+").matcher(s);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (m.find()) out.write(Integer.parseInt(m.group()) & 0xff);
        return out.toByteArray();
    }

    /** The file extension of an output, from its first bytes, so the files
     *  left for inspection open as what they are. */
    static String extension(byte[] b) {
        String head = new String(b, 0, Math.min(b.length, 8), StandardCharsets.ISO_8859_1);
        if (head.startsWith("\u0089PNG")) return "png";
        if (head.startsWith("%PDF")) return "pdf";
        if (head.startsWith("%!PS")) return "eps";
        if (head.startsWith("<?xml") || head.startsWith("<svg")) return "svg";
        return "out";
    }

    /** Counts one case; the cases run in parallel. */
    static synchronized void tally(boolean ok) {
        total++;
        if (!ok) failures++;
    }

    static synchronized void compare(String name, byte[] ref, byte[] ours, Path dir) throws IOException {
        total++;
        Files.write(dir.resolve("ref." + extension(ref)), ref);
        Files.write(dir.resolve("ours." + extension(ours)), ours);
        if (java.util.Arrays.equals(ref, ours)) {
            System.out.println("[api-cases] " + name + " : BYTE-IDENTICAL (" + ref.length + " bytes)");
            return;
        }
        failures++;
        int i = 0;
        while (i < Math.min(ref.length, ours.length) && ref[i] == ours[i]) i++;
        System.err.println("[api-cases] " + name + ": DIFFERS (ref " + ref.length + " B, ours "
                + ours.length + " B, first gap at offset " + i + ") - see " + dir);
    }

    // --- utilities -----------------------------------------------------------

    static Path caseDir(String name) throws IOException {
        Path dir = CASES.resolve(name);
        Files.createDirectories(dir);
        return dir;
    }

    static String rel(Path dir) { return dir.toString(); }   // root-relative -> typst path /...

    static String readTrim(String p) throws IOException {
        Path f = Path.of(p);
        return Files.exists(f) ? Files.readString(f).trim() : "";
    }

    static byte[] exec(List<String> cmd, Path cwd, byte[] stdin, String... extraEnvs) throws Exception {
        return exec(cmd, cwd, stdin, false, extraEnvs);
    }

    /** allowErrorExit: ALSO tolerates exit code 200 (the CLI's -pipe error
     *  diagram) - the banner's bytes ARE the ground truth of those cases. */
    static byte[] exec(List<String> cmd, Path cwd, byte[] stdin, boolean allowErrorExit,
            String... extraEnvs) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (cwd != null) pb.directory(cwd.toFile());
        pb.environment().put("TZ", "UTC");
        if (extraEnvs != null) for (String extraEnv : extraEnvs) {
            if (extraEnv == null) continue;
            int eq = extraEnv.indexOf('=');
            pb.environment().put(extraEnv.substring(0, eq), extraEnv.substring(eq + 1));
        }
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process p = pb.start();
        if (stdin != null) { p.getOutputStream().write(stdin); }
        p.getOutputStream().close();
        byte[] out = p.getInputStream().readAllBytes();
        int rc = p.waitFor();
        if (rc != 0 && !(allowErrorExit && rc == 200))
            throw new IOException("failed: " + String.join(" ", cmd));
        return out;
    }
}
