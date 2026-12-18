// PROVENANCE: our own harness. Category: test. Source-launch from the root:
//   java tests/CliArgsCases.java        (dist/full/plantuml.wasm up to date required)
//
// BYTE-IDENTITY cases for the `cli:` and `env:` arguments of render-puml
// (upstream CLI argv routed through CliParsed/CliOptions inside the wasm, cf.
// patches/MANIFEST.md cli-args-wasm; env dict served to every System.getenv
// site, cf. env-pin; the reference side sets the SAME variables on the CLI
// subprocess). For each parity case:
//   1. reference CLI: pristine jar + font wrapper + clock/random cli-overlay
//      (the SAME machinery as tests/GenRefs.java, prepared by
//      ApiByteCases.prep()), invoked with the flags under test plus the CLI
//      spelling of the wasm-side `format:` argument (refArgv) + -pipe;
//   2. wasm: .typ calling render-puml(src, format: ..., cli: (...)) via
//      typst eval;
//   3. byte-for-byte comparison (project contract).
//
// Alias forms (-tsvg vs --format svg, -darkmode vs --dark-mode, ...) resolve
// in CliParsed, which is the SAME verbatim code on both sides: testing every
// alias would test upstream against itself. The matrix instead covers every
// RENDER-RELEVANT dimension once per semantic: each --format token, each
// FileFormatOption toggle, each config-line flag family (-S/-P/-D/--theme/
// -filename), the newpage page index, and values containing spaces (the argv
// list carries them as single entries, like execve).
//
// Cases the CLI has no comparable output for (refusals) assert that render
// returns 1 with the expected message, plus cross-render state isolation
// (GlobalConfig / system property resets).
//
// dot-dependent layouts (svek) are avoided on the reference side (no native
// graphviz in this harness, same constraint as ApiByteCases): XMI/SCXML/
// GraphML export the MODEL without layout, class parity cases stick to them;
// -debugsvek is asserted wasm-side (output must differ from the non-flag
// render of the same source).
//
// Environment variable inventory (every getenv-reachable name in the
// 1.2026.6 jar, enumerated from bytecode). Render-relevant, TESTED here:
// PLANTUML_LIMIT_SIZE (raster cap), PLANTUML_SECURITY_PROFILE (%getenv
// gate), PLANTUML_ALLOW_JAVASCRIPT_IN_LINK (link sanitizing), plus arbitrary
// names through %getenv. NOT testable in this harness, no render effect on a
// single in-memory diagram: GRAPHVIZ_DOT/PATH (external dot lookup; the wasm
// embeds graphviz), DISPLAY/WAYLAND_DISPLAY (GUI), PLANTUML_STATS/
// PLANTUML_LOGDATA (stats/log files), vizjs (external js engine),
// PLANTUML_DEFAULT_CONFIG_FILENAME (reads a FILE, no FS under WASI: same
// bucket as -config/-I), plantuml.allowlist.url and
// plantuml.security.allowNonSSLAuth (network fetch policies; no network on
// either harness side).

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class CliArgsCases {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final Path CASES = Path.of("target/cli-cases");

    static int failures = 0;
    static int total = 0;

    static final String SEQ = "@startuml\nAlice -> Bob : hello flags\nBob --> Alice : reply\n@enduml\n";
    static final String CLASSD = "@startuml\nclass Person {\n  +name : String\n}\nclass Order\nPerson \"1\" -- \"*\" Order\n@enduml\n";
    static final String STATED = "@startuml\n[*] --> Idle\nIdle --> Busy : work\nBusy --> [*]\n@enduml\n";
    static final String COMPD = "@startuml\n[First] --> [Second]\n@enduml\n";
    static final String NEWPAGE = "@startuml\nAlice -> Bob : page one\nnewpage\nBob -> Alice : page two\n@enduml\n";

    public static void main(String[] args) throws Exception {
        ApiByteCases.prep();

        interface Case { void run() throws Exception; }
        Case[] cases = {
            // channel parity: the cli path must be byte-identical to the
            // legacy format-blob path for a neutral argv.
            CliArgsCases::caseChannelParity,
            // --format tokens (one source each, routing proof; corpus-wide
            // driver parity is MeasureFormats' job).
            () -> caseFormat("fmt-svg", "svg", SEQ),
            () -> caseFormat("fmt-png", "png", SEQ),
            () -> caseFormat("fmt-atxt", "atxt", SEQ),
            () -> caseFormat("fmt-utxt", "utxt", SEQ),
            () -> caseFormat("fmt-eps", "eps", SEQ),
            () -> caseFormat("fmt-eps-text", "eps-text", SEQ),
            () -> caseFormat("fmt-vdx", "vdx", SEQ),
            () -> caseFormat("fmt-braille", "braille", SEQ),
            () -> caseFormat("fmt-html5", "html5", SEQ),
            () -> caseFormat("fmt-xmi", "xmi", CLASSD),
            () -> caseFormat("fmt-xmi-argo", "xmi-argo", CLASSD),
            () -> caseFormat("fmt-xmi-star", "xmi-star", CLASSD),
            () -> caseFormat("fmt-scxml", "scxml", STATED),
            () -> caseFormat("fmt-graphml", "graphml", COMPD),
            // FileFormatOption toggles.
            () -> caseParity("darkmode", "svg", SEQ, List.of("-darkmode")),
            () -> caseParity("darkmode-png", "png", SEQ, List.of("-darkmode")),
            () -> caseParity("nometadata", "svg", SEQ, List.of("-nometadata")),
            () -> caseParity("nometadata-png", "png", SEQ, List.of("-nometadata")),
            CliArgsCases::caseDebugSvek,
            // config-line flags: skinparam / pragma / define / theme / filename.
            () -> caseParity("skinparam", "svg", SEQ, List.of("-SbackgroundColor=red")),
            () -> caseParity("skinparam-two", "svg", SEQ,
                    List.of("-SbackgroundColor=red", "-SsequenceArrowColor=green")),
            () -> caseParity("skinparam-space", "svg", SEQ,
                    List.of("-SdefaultFontName=DejaVu Sans Mono")),
            () -> caseParity("skinparam-locked", "svg",
                    "@startuml\nskinparam backgroundColor blue\nAlice -> Bob : locked wins\n@enduml\n",
                    List.of("-SbackgroundColor=red")),
            () -> caseParity("pragma-teoz", "svg", SEQ, List.of("-Pteoz=true")),
            () -> caseParity("define-ifdef", "svg",
                    "@startuml\n!ifdef FLAG\nAlice -> Bob : flag set\n!else\nAlice -> Bob : no flag\n!endif\n@enduml\n",
                    List.of("-DFLAG=1")),
            () -> caseParity("define-subst", "svg",
                    "@startuml\nAlice -> Bob : hello NAME\n@enduml\n",
                    List.of("-DNAME=World")),
            () -> caseParity("filename", "svg",
                    "@startuml\ntitle %filename()\nAlice -> Bob : named\n@enduml\n",
                    List.of("-filename", "fromflag.puml")),
            CliArgsCases::caseThemeFlag,
            CliArgsCases::caseCharsetLatin1,
            CliArgsCases::caseCharsetWin1252, CliArgsCases::caseCharsetKoi8,
            // Multi-byte charsets via the rank-run tables (CharsetData):
            // Shift_JIS, GBK, Big5, GB18030 (incl. its 4-byte linear space).
            CliArgsCases::caseCharsetSjis, CliArgsCases::caseCharsetGbk,
            CliArgsCases::caseCharsetSjisMalformed,
            CliArgsCases::caseCharsetBig5, CliArgsCases::caseCharsetGb18030,
            // Stateful charsets through the ported OpenJDK decoders
            // (PortedCharsets): FULL 173/173 JDK coverage.
            CliArgsCases::caseCharsetIso2022Jp, CliArgsCases::caseCharsetIso2022Kr,
            CliArgsCases::caseCharsetIbm930, CliArgsCases::caseCharsetUtf32,
            CliArgsCases::caseCharsetJisAutoDetect, CliArgsCases::caseCharsetUtf16,
            // Only an UNKNOWN charset name refuses now (the CLI crashes on
            // UnsupportedCharsetException; we render the refusal).
            () -> caseWasmError("charset-unknown-refused", "svg",
                    List.of("-charset", "no-such-charset"), "unsupported charset"),
            // -config / -I: config-line files resolved in resources: (the
            // reference CLI reads the real files staged in its cwd).
            CliArgsCases::caseConfigFlag,
            CliArgsCases::caseIncludeFlag,
            CliArgsCases::caseIncludeGlob,
            CliArgsCases::caseIncludeGlobEmpty,
            () -> caseWasmError("config-missing", "svg", List.of("-config", "absent.puml"),
                    "absent.puml"),
            CliArgsCases::caseEnvDefaultConfig,
            // a resource whose reference contains SPACES (include path and
            // -config path): the keymap wire and the as-written key rule are
            // length-prefixed, no textual splitting anywhere.
            CliArgsCases::caseResourceSpaces,
            // newpage page selection.
            () -> caseParity("pageindex-0", "svg", NEWPAGE, List.of("-pipeimageindex", "0")),
            () -> caseParity("pageindex-1", "svg", NEWPAGE, List.of("-pipeimageindex", "1")),
            // raster cap through the cli define channel (posts the System
            // property, property-first upstream order).
            CliArgsCases::caseCliLimitDefine,
            // Precedence: an explicit format flag inside cli overrides the
            // format: argument (the wasm asks the parser, the reference just
            // receives the user flag; format: "svg" must NOT reach the ref).
            () -> caseParityRaw("cli-format-wins", "svg", SEQ,
                    List.of("-tpng"), List.of("-tpng")),
            () -> caseParityRaw("cli-format-long-wins", "svg", SEQ,
                    List.of("--format", "png"), List.of("--format", "png")),
            // Upstream duplicate rules, measured on the host JVM and pinned
            // here (the precedence documentation relies on them): value flags
            // and --format keep their FIRST occurrence, -S/-D maps keep the
            // LAST one per key.
            () -> caseParity("dup-skinparam-lastwins", "svg", SEQ,
                    List.of("-SbackgroundColor=red", "-SbackgroundColor=green")),
            () -> caseParityRaw("dup-format-firstwins", "svg", SEQ,
                    List.of("--format", "png", "--format", "svg"),
                    List.of("--format", "png", "--format", "svg")),
            () -> caseParity("dup-pageindex-firstwins", "svg", NEWPAGE,
                    List.of("-pipeimageindex", "1", "-pipeimageindex", "0")),
            // Upstream fromCli collision: the "eps" token maps to
            // LATEX_DETERMINISTIC (measured; that is why the format: argument
            // resolves its own tokens). A user passing it inside cli gets the
            // clean not-compiled refusal naming the real upstream target.
            () -> caseWasmError("cli-format-eps-collision", "svg",
                    List.of("--format", "eps"), "LATEX_DETERMINISTIC"),
            // Precedence between the two cap channels: the cli define (a
            // System property) beats the env entry, upstream property-first
            // order in SecurityUtils.getenv, same as the real CLI.
            CliArgsCases::caseDefineOverEnv,
            // The CLI silently treats an unknown single-dash flag as a
            // remaining file argument (measured: exit 0, normal render):
            // parity, not an error.
            () -> caseParity("unknown-flag", "svg", SEQ, List.of("-zorglub")),
            // wasm-side behaviour (no CLI ground truth: refusals + isolation).
            // A refusal is the bare message, for the user: no phase, no
            // exception class.
            () -> caseWasmError("action-refused", "svg", List.of("-version"),
                    "plugin errored with: CLI action flags such as -version or -help are not supported"),
            // (-tpdf is now a fully supported, byte-identical format: covered by
            // MeasureFormats */pdf 364/364 and ApiByteCases caseImgJpegPdf. The
            // former "pdf-refused" negative case is gone.)
            // upstream 1.2026.6 itself throws UOE(BASE64) from createUGraphic
            // (exit 1, empty stdout): crash parity, render returns 1 with the
            // UOE message.
            () -> caseWasmError("base64-crash-parity", "base64", List.of("-charset", "UTF-8"), "BASE64"),
            // xmi-custom only reaches the stubbed ServiceLoader path through
            // the cuca makers (class/state); a sequence diagram has its own
            // XMI maker and renders.
            () -> caseWasmError("xmi-custom-stub", "xmi-custom", CLASSD, List.of("-nometadata"), "xmi:custom"),
            CliArgsCases::caseIsolationConfig,
            CliArgsCases::caseIsolationLimit,
            // env: dict, both channels: the dict plays the process environment
            // (%getenv builtin; SecurityUtils property-first order untouched).
            CliArgsCases::caseEnvGetenvLegacy,
            () -> caseEnvParity("env-getenv-cli", List.of("-charset", "UTF-8")),
            CliArgsCases::caseEnvLimit,
            CliArgsCases::caseEnvIsolation,
            // PLANTUML_SECURITY_PROFILE: INTERNET forbids %getenv reads (and
            // more); parity, plus a wasm-side proof the profile ACTED (the
            // output must differ from the LEGACY-profile render of the same
            // source). SecurityUtils caches the profile per process, reset per
            // render wasm-side (env-pin).
            CliArgsCases::caseEnvSecurityProfile,
            CliArgsCases::caseEnvProfileSandbox,
            CliArgsCases::caseEnvProfileInsecure,
            CliArgsCases::caseEnvProfileIsolation,
            // PLANTUML_ALLOW_JAVASCRIPT_IN_LINK: javascript: hyperlinks are
            // sanitized unless allowed; parity for both values, plus a
            // wasm-side proof the two outputs differ.
            CliArgsCases::caseEnvJsLink,
        };
        // A crashing case (typst abort, wasm trap) counts as ONE failure and
        // must not abort the batch: every other case still runs and reports.
        var pool = java.util.concurrent.Executors.newFixedThreadPool(
                Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
        var futs = new ArrayList<java.util.concurrent.Future<?>>();
        for (Case c : cases) futs.add(pool.submit(() -> {
            try { c.run(); }
            catch (Throwable t) {
                synchronized (CliArgsCases.class) { total++; failures++; }
                synchronized (CliArgsCases.class) {
                    System.err.println("[cli-args] case CRASHED:");
                    t.printStackTrace();
                }
            }
            return null;
        }));
        pool.shutdown();
        for (var f : futs) f.get();

        System.out.println("[cli-args] TOTAL : " + (total - failures) + "/" + total);
        if (failures > 0) { System.err.println("[cli-args] " + failures + " FAILURE(S)"); System.exit(1); }
        System.out.println("[cli-args] OK: all cases pass");
    }

    // --- case kinds --------------------------------------------------------

    /** Same neutral argv through both wasm channels: `cli:` path must be
     *  byte-identical to the legacy format-blob path. */
    static void caseChannelParity() throws Exception {
        Path dir = caseDir("channel-parity");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        byte[] legacy = wasmRender(dir, "svg", null);
        byte[] viaCli = wasmRender(dir, "svg", List.of("-charset", "UTF-8"));
        compare("channel-parity", legacy, viaCli, dir);
    }

    static void caseFormat(String name, String fmt, String source) throws Exception {
        caseParity(name, fmt, source, List.of("-charset", "UTF-8"));
    }

    /** Core parity: wasm render-puml(format:, cli: flags) vs reference CLI
     *  invoked with the equivalent argv (format flag prepended). */
    static void caseParity(String name, String fmt, String source, List<String> flags) throws Exception {
        caseParityRaw(name, fmt, source, refArgv(fmt, flags), flags);
    }

    /** Parity with an explicit reference argv, for precedence cases where the
     *  wasm `format:` argument must NOT translate into a reference flag
     *  (because the user's cli flags override it). */
    static void caseParityRaw(String name, String fmt, String source, List<String> refArgv,
            List<String> flags) throws Exception {
        Path dir = caseDir(name);
        Files.writeString(dir.resolve("case.puml"), source);
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv, List.of());
        byte[] ours = wasmRender(dir, fmt, flags);
        compare(name, ref, ours, dir);
    }

    /** -charset: the CLI decodes its input (stdin here) with the given
     *  charset; the wasm re-decodes the raw source blob the same way (bytes
     *  travel unchanged through the ABI, so a latin-1 file read with
     *  `encoding: none` renders byte-identically). */
    static void caseCharsetLatin1() throws Exception {
        Path dir = caseDir("charset-latin1");
        String source = "@startuml\nAlice -> Bob : café crème déjà\n@enduml\n";
        Files.write(dir.resolve("case.puml"),
                source.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        List<String> flags = List.of("-charset", "ISO-8859-1");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\", encoding: none)\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"svg\", cli: (\"-charset\", \"ISO-8859-1\")))) <bytes>\n");
        byte[] ours = typstQuery(typ);
        compare("charset-latin1", ref, ours, dir);
    }

    /** -charset windows-1252: exercises the points OUTSIDE latin-1 (0x80 =
     *  euro, 0x9C = oe ligature) served by the build-generated tables
     *  (CharsetTables, emitted by the container's JDK). */
    static void caseCharsetWin1252() throws Exception {
        Path dir = caseDir("charset-win1252");
        String source = "@startuml\nAlice -> Bob : prix 15\u20ac pour l'\u0153uvre\n@enduml\n";
        Files.write(dir.resolve("case.puml"), source.getBytes("windows-1252"));
        List<String> flags = List.of("-charset", "windows-1252");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\", encoding: none)\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"svg\", cli: (\"-charset\", \"windows-1252\")))) <bytes>\n");
        byte[] ours = typstQuery(typ);
        compare("charset-win1252", ref, ours, dir);
    }

    /** -charset KOI8-R: Cyrillic via the generated tables (and the JDK
     *  lowercase `koi8-r` alias, resolved as on the CLI). */
    static void caseCharsetKoi8() throws Exception {
        Path dir = caseDir("charset-koi8");
        String source = "@startuml\nAlice -> Bob : \u043f\u0440\u0438\u0432\u0435\u0442\n@enduml\n";
        Files.write(dir.resolve("case.puml"), source.getBytes("KOI8-R"));
        List<String> flags = List.of("-charset", "koi8-r");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\", encoding: none)\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"svg\", cli: (\"-charset\", \"koi8-r\")))) <bytes>\n");
        byte[] ours = typstQuery(typ);
        compare("charset-koi8", ref, ours, dir);
    }

    /** Shared parity leg for -charset: the source is written in CHARSET
     *  bytes, the CLI decodes it with -charset, the wasm re-decodes the raw
     *  blob through the generated tables (CharsetData, probed from the
     *  build JDK's own decoders). */
    static void caseCharsetParity(String name, String charset, String flagName, String text)
            throws Exception {
        Path dir = caseDir(name);
        String source = "@startuml\nAlice -> Bob : " + text + "\n@enduml\n";
        Files.write(dir.resolve("case.puml"), source.getBytes(charset));
        List<String> flags = List.of("-charset", flagName);
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\", encoding: none)\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"svg\", cli: (\"-charset\", \"" + flagName + "\")))) <bytes>\n");
        byte[] ours = typstQuery(typ);
        compare(name, ref, ours, dir);
    }

    /** MALFORMED/UNMAPPED multi-byte input under -charset: pins the decoder
     *  ERROR-PATH parity (the CharsetTables replacement-granularity
     *  approximation). Probes: a structurally valid but UNMAPPED Shift_JIS
     *  pair (0x85 0x40, gaiji zone: the JDK consumes BOTH bytes for one
     *  U+FFFD), and a valid lead followed by an invalid trail (0x83 0x20:
     *  the JDK consumes the lead only, then re-decodes the space). */
    static void caseCharsetSjisMalformed() throws Exception {
        Path dir = caseDir("charset-sjis-malformed");
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        bos.writeBytes("@startuml\nAlice -> Bob : A".getBytes("US-ASCII"));
        bos.write(0x85); bos.write(0x40);   // unmapped pair
        bos.writeBytes("B".getBytes("US-ASCII"));
        bos.write(0x83); bos.write(0x20);   // valid lead + invalid trail
        bos.writeBytes("C\n@enduml\n".getBytes("US-ASCII"));
        Files.write(dir.resolve("case.puml"), bos.toByteArray());
        List<String> flags = List.of("-charset", "shift_jis");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/case.puml\", encoding: none)\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"svg\", cli: (\"-charset\", \"shift_jis\")))) <bytes>\n");
        byte[] ours = typstQuery(typ);
        compare("charset-sjis-malformed", ref, ours, dir);
    }

    static void caseCharsetSjis() throws Exception {
        caseCharsetParity("charset-sjis", "Shift_JIS", "shift_jis",
                "こんにちは 漢字 ｶﾅ");
    }
    static void caseCharsetGbk() throws Exception {
        caseCharsetParity("charset-gbk", "GBK", "GBK",
                "你好世界 黛");
    }
    static void caseCharsetBig5() throws Exception {
        caseCharsetParity("charset-big5", "Big5", "big5",
                "你好 龍 歡迎");
    }
    static void caseCharsetGb18030() throws Exception {
        // U+20000 (CJK Ext B) sits in the 4-byte linear space; U+20AC and
        // U+0101 exercise the 2-byte table.
        caseCharsetParity("charset-gb18030", "GB18030", "gb18030",
                "你好 € 𠀀 ā");
    }

    /** Stateful charsets through the VERBATIM-PORTED OpenJDK decoders
     *  (PortedCharsets): escape-driven ISO-2022, SI/SO EBCDIC, BOM
     *  sniffers, JIS auto-detection. */
    static void caseCharsetIso2022Jp() throws Exception {
        caseCharsetParity("charset-iso2022jp", "ISO-2022-JP", "iso-2022-jp",
                "こんにちは 漢字 mixte ascii");
    }
    static void caseCharsetIso2022Kr() throws Exception {
        caseCharsetParity("charset-iso2022kr", "ISO-2022-KR", "ISO-2022-KR",
                "안녕하세요 세계");
    }
    static void caseCharsetIbm930() throws Exception {
        caseCharsetParity("charset-ibm930", "x-IBM930", "x-IBM930",
                "abc 日本 xyz");
    }
    static void caseCharsetUtf32() throws Exception {
        caseCharsetParity("charset-utf32", "UTF-32", "UTF-32",
                "utf32 été 𠀀");
    }
    static void caseCharsetJisAutoDetect() throws Exception {
        // SJIS bytes under the auto-detector (the CLI's JDK sniffs SJIS too).
        caseCharsetParity("charset-jisautodetect", "Shift_JIS", "x-JISAutoDetect",
                "こんにちは 漢字");
    }
    static void caseCharsetUtf16() throws Exception {
        // classlib leg (TeaVM UTF-16): BOM emitted by getBytes, must match.
        caseCharsetParity("charset-utf16", "UTF-16", "UTF-16",
                "utf16 été");
    }

    /** `--theme NAME` flag: the CLI reads puml-theme-NAME.puml from its cwd,
     *  the wasm gets the same bytes through the `resources:` dict (the flag only
     *  injects the `!theme NAME` config line; resolution stays the themes
     *  argument's job, as for the in-source directive). */
    static void caseThemeFlag() throws Exception {
        Path dir = caseDir("theme-flag");
        String theme = "skinparam sequenceParticipantBackgroundColor #FFCC00\n"
                + "skinparam sequenceArrowColor #0044CC\n";
        Files.writeString(dir.resolve("puml-theme-cliargs.puml"), theme);
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("--theme", "cliargs");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"puml-theme-cliargs.puml\": read(\"/" + rel(dir) + "/puml-theme-cliargs.puml\", encoding: none))");
        compare("theme-flag", ref, ours, dir);
    }

    /** -debugsvek needs a svek layout, which the reference harness cannot run
     *  (no native dot). Measured on the host CLI 1.2026.6 (with dot): the flag
     *  produces byte-IDENTICAL svg output on this diagram, so parity =
     *  NEUTRALITY: the flagged wasm render must equal the plain one (and not
     *  crash). */
    static void caseDebugSvek() throws Exception {
        Path dir = caseDir("debugsvek");
        Files.writeString(dir.resolve("case.puml"), CLASSD);
        Files.writeString(dir.resolve("case2.puml"), CLASSD);
        byte[] plain = wasmRender(dir, "svg", List.of("-charset", "UTF-8"));
        Path typ2 = dir.resolve("case2.typ");
        Files.writeString(typ2, typSource(dir, "case2.puml", "svg", List.of("-debugsvek"), ""));
        byte[] debug = typstQuery(typ2);
        compare("debugsvek(neutral like the CLI)", plain, debug, dir);
    }

    static final String WIDE_SRC = "@startuml\nAlice -> Bob : a message that stretches the canvas well beyond the cap\n"
            + "Bob --> Alice : and a long reply keeping the diagram wide\n@enduml\n";

    /** Raster cap through a cli define: both sides get -DPLANTUML_LIMIT_SIZE
     *  (a System property, property-first upstream order); PNG cropped
     *  identically. */
    static void caseCliLimitDefine() throws Exception {
        Path dir = caseDir("cli-limit-define");
        Files.writeString(dir.resolve("case.puml"), WIDE_SRC);
        List<String> flags = List.of("-DPLANTUML_LIMIT_SIZE=120", "-charset", "UTF-8");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("png", flags), List.of());
        byte[] ours = wasmRender(dir, "png", flags);
        compare("cli-limit-define", ref, ours, dir);
    }

    /** Both cap channels at once: cli define 120 AND env entry 200; the
     *  define wins (SecurityUtils.getenv reads the System property before the
     *  environment). Reference: same define argv + same env var. */
    static void caseDefineOverEnv() throws Exception {
        Path dir = caseDir("define-over-env");
        Files.writeString(dir.resolve("case.puml"), WIDE_SRC);
        List<String> flags = List.of("-DPLANTUML_LIMIT_SIZE=120");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("png", flags), List.of(),
                List.of("PLANTUML_LIMIT_SIZE=200"));
        byte[] ours = wasmRender(dir, "png", flags,
                ", env: (\"PLANTUML_LIMIT_SIZE\": \"200\")");
        compare("define-over-env", ref, ours, dir);
    }

    /** -config file: every line lands in the config, after @startuml. */
    static void caseConfigFlag() throws Exception {
        Path dir = caseDir("cli-config");
        Files.writeString(dir.resolve("charte.puml"),
                "skinparam backgroundColor #FFFBEE\nskinparam sequenceArrowColor #7700AA\nhide footbox\n");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("-config", "charte.puml");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"charte.puml\": read(\"/" + rel(dir) + "/charte.puml\", encoding: none))");
        compare("cli-config", ref, ours, dir);
    }

    /** -I single file (inline flag form). */
    static void caseIncludeFlag() throws Exception {
        Path dir = caseDir("cli-include-flag");
        Files.writeString(dir.resolve("style.iuml"), "skinparam sequenceArrowColor #227722\n");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("-Istyle.iuml");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"style.iuml\": read(\"/" + rel(dir) + "/style.iuml\", encoding: none))");
        compare("cli-include-flag", ref, ours, dir);
    }

    /** -I with a wildcard: expansion over the resources keys, SORTED like
     *  upstream FileGroup. Both entries set the same skinparam differently so
     *  a wrong expansion order breaks byte parity. */
    static void caseIncludeGlob() throws Exception {
        Path dir = caseDir("cli-include-glob");
        Files.createDirectories(dir.resolve("sub"));
        Files.writeString(dir.resolve("sub/a.iuml"),
                "skinparam sequenceArrowColor #111111\nskinparam backgroundColor #F4FFF4\n");
        Files.writeString(dir.resolve("sub/b.iuml"),
                "skinparam sequenceArrowColor #BB0055\n");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("-Isub/*.iuml");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"sub/a.iuml\": read(\"/" + rel(dir) + "/sub/a.iuml\", encoding: none), "
                + "\"sub/b.iuml\": read(\"/" + rel(dir) + "/sub/b.iuml\", encoding: none))");
        compare("cli-include-glob", ref, ours, dir);
    }

    /** -I wildcard matching nothing: silent on both sides, the render equals
     *  the flagless one. Measured upstream nuance: the CLI is silent when the
     *  pattern's directory exists with no match (this case) and errors when
     *  the directory itself is missing, a notion a flat dict cannot express:
     *  the comparable semantics is the existing-dir one. */
    static void caseIncludeGlobEmpty() throws Exception {
        Path dir = caseDir("cli-include-glob-empty");
        Files.createDirectories(dir.resolve("sub"));
        Files.writeString(dir.resolve("sub/a.iuml"), "skinparam sequenceArrowColor #111111\n");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("-Isub/*.zzz");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"sub/a.iuml\": read(\"/" + rel(dir) + "/sub/a.iuml\", encoding: none))");
        compare("cli-include-glob-empty", ref, ours, dir);
    }

    /** PLANTUML_DEFAULT_CONFIG_FILENAME: the default config file, same
     *  upstream funnel as -config (the CliOptions constructor), so it applies
     *  on the cli channel; the wasm resolves it in resources:, the reference
     *  CLI reads the real file named by its environment. */
    static void caseEnvDefaultConfig() throws Exception {
        Path dir = caseDir("env-default-config");
        Files.writeString(dir.resolve("defconf.puml"), "skinparam sequenceArrowColor #AA5500\n");
        Files.writeString(dir.resolve("case.puml"), SEQ);
        List<String> flags = List.of("-charset", "UTF-8");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of(),
                List.of("PLANTUML_DEFAULT_CONFIG_FILENAME=defconf.puml"));
        byte[] ours = wasmRender(dir, "svg", flags,
                ", env: (\"PLANTUML_DEFAULT_CONFIG_FILENAME\": \"defconf.puml\")"
                + ", resources: (\"defconf.puml\": read(\"/" + rel(dir) + "/defconf.puml\", encoding: none))");
        compare("env-default-config", ref, ours, dir);
    }

    /** References with spaces: `!include my style.iuml` in the source and a
     *  `-config` path with a space; the reference CLI reads the same
     *  space-named files from its cwd. */
    static void caseResourceSpaces() throws Exception {
        Path dir = caseDir("resource-spaces");
        Files.writeString(dir.resolve("my style.iuml"), "skinparam sequenceArrowColor #008877\n");
        Files.writeString(dir.resolve("house style.puml"), "skinparam backgroundColor #FFF3F9\n");
        Files.writeString(dir.resolve("case.puml"),
                "@startuml\n!include my style.iuml\nAlice -> Bob : spaced refs\n@enduml\n");
        List<String> flags = List.of("-config", "house style.puml");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of());
        byte[] ours = wasmRender(dir, "svg", flags,
                ", resources: (\"my style.iuml\": read(\"/" + rel(dir) + "/my style.iuml\", encoding: none), "
                + "\"house style.puml\": read(\"/" + rel(dir) + "/house style.puml\", encoding: none))");
        compare("resource-spaces", ref, ours, dir);
    }

    /** Three probes: a plantuml-prefixed variable, a plain one, an absent
     *  one. The API defaults the security profile to INSECURE (every env
     *  entry is host-provided, nothing to hide from %getenv), so BOTH real
     *  probes must render; the reference CLI mirrors the default with the
     *  same variable made explicit. An explicit profile in env: restores the
     *  upstream gating (cf. env-profile-internet). */
    static final String ENV_SRC = "@startuml\ntitle [%getenv(\"PLANTUML_WASM_TEST\")]-[%getenv(\"WASM_STAGE\")]-[%getenv(\"PLANTUML_WASM_ABSENT\")]\n"
            + "Alice -> Bob : env case\n@enduml\n";

    static final List<String> ENV_REF = List.of("PLANTUML_WASM_TEST=green-42", "WASM_STAGE=blue-7",
            "PLANTUML_SECURITY_PROFILE=INSECURE");
    static final String ENV_TYP = ", env: (\"PLANTUML_WASM_TEST\": \"green-42\", \"WASM_STAGE\": \"blue-7\")";

    /** `env:` on the LEGACY channel (no cli argument at all), with the
     *  explicit counterpart of the drop assertions: WITHOUT a profile in the
     *  dict, NOTHING is dropped, both probes must render (the dropping side
     *  is asserted by env-profile-internet and env-profile-sandbox). */
    static void caseEnvGetenvLegacy() throws Exception {
        Path dir = caseDir("env-getenv-legacy");
        Files.writeString(dir.resolve("case.puml"), ENV_SRC);
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", List.of()), List.of(), ENV_REF);
        byte[] ours = wasmRender(dir, "svg", null, ENV_TYP);
        compare("env-getenv-legacy", ref, ours, dir);
        String s = new String(ours, StandardCharsets.UTF_8);
        synchronized (CliArgsCases.class) {
            total++;
            if (s.contains("green-42") && s.contains("blue-7")) {
                System.out.println("[cli-args] env-getenv-nodrop-effect : OK (no variable hidden without an explicit profile)");
            } else {
                failures++;
                System.err.println("[cli-args] env-getenv-nodrop-effect : FAILED (a probe is missing without a profile): see " + dir);
            }
        }
    }

    /** `env:` alongside the cli channel. */
    static void caseEnvParity(String name, List<String> flags) throws Exception {
        Path dir = caseDir(name);
        Files.writeString(dir.resolve("case.puml"), ENV_SRC);
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", flags), List.of(), ENV_REF);
        byte[] ours = wasmRender(dir, "svg", flags, ENV_TYP);
        compare(name, ref, ours, dir);
    }

    /** PLANTUML_LIMIT_SIZE through env alone: the entry must reach
     *  getenvImageLimit and crop like the CLI env var. */
    static void caseEnvLimit() throws Exception {
        Path dir = caseDir("env-limit");
        String puml = "@startuml\nAlice -> Bob : a message that stretches the canvas well beyond the cap\n"
                + "Bob --> Alice : and a long reply keeping the diagram wide\n@enduml\n";
        Files.writeString(dir.resolve("case.puml"), puml);
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("png", List.of()), List.of(),
                List.of("PLANTUML_LIMIT_SIZE=120"));
        byte[] ours = wasmRender(dir, "png", null,
                ", env: (\"PLANTUML_LIMIT_SIZE\": \"120\")");
        compare("env-limit", ref, ours, dir);
    }

    /** PLANTUML_SECURITY_PROFILE=INTERNET: %getenv keeps reading
     *  plantuml-prefixed variables but refuses the plain ones (upstream
     *  canWeReadThisEnvironmentVariable; the default profile INSECURE reads
     *  both, cf. the env-getenv cases); byte parity, plus the wasm-side proof
     *  the profile ACTED (green-42 kept, blue-7 gone). */
    static void caseEnvSecurityProfile() throws Exception {
        Path dir = caseDir("env-profile-internet");
        Files.writeString(dir.resolve("case.puml"), ENV_SRC);
        List<String> refEnv = new ArrayList<>(ENV_REF);
        refEnv.add("PLANTUML_SECURITY_PROFILE=INTERNET");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", List.of()), List.of(), refEnv);
        byte[] ours = wasmRender(dir, "svg", null,
                ", env: (\"PLANTUML_WASM_TEST\": \"green-42\", \"WASM_STAGE\": \"blue-7\", \"PLANTUML_SECURITY_PROFILE\": \"INTERNET\")");
        compare("env-profile-internet", ref, ours, dir);
        String s = new String(ours, StandardCharsets.UTF_8);
        synchronized (CliArgsCases.class) {
            total++;
            if (s.contains("green-42") && !s.contains("blue-7")) {
                System.out.println("[cli-args] env-profile-internet-effect : OK (non-plantuml variable blocked by the profile)");
            } else {
                failures++;
                System.err.println("[cli-args] env-profile-internet-effect : FAILED (blue-7 visible or green-42 absent under INTERNET): see " + dir);
            }
        }
    }

    /** PLANTUML_SECURITY_PROFILE=SANDBOX: measured upstream, %getenv under
     *  SANDBOX still reads plantuml-prefixed names and hides the rest (same
     *  visibility rule as INTERNET); parity, plus the wasm-side proof of that
     *  exact drop pattern. */
    static void caseEnvProfileSandbox() throws Exception {
        Path dir = caseDir("env-profile-sandbox");
        Files.writeString(dir.resolve("case.puml"), ENV_SRC);
        List<String> refEnv = List.of("PLANTUML_WASM_TEST=green-42", "WASM_STAGE=blue-7",
                "PLANTUML_SECURITY_PROFILE=SANDBOX");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", List.of()), List.of(), refEnv);
        byte[] ours = wasmRender(dir, "svg", null,
                ", env: (\"PLANTUML_WASM_TEST\": \"green-42\", \"WASM_STAGE\": \"blue-7\", \"PLANTUML_SECURITY_PROFILE\": \"SANDBOX\")");
        compare("env-profile-sandbox", ref, ours, dir);
        String s = new String(ours, StandardCharsets.UTF_8);
        synchronized (CliArgsCases.class) {
            total++;
            if (s.contains("green-42") && !s.contains("blue-7")) {
                System.out.println("[cli-args] env-profile-sandbox-effect : OK (non-plantuml hidden under SANDBOX, prefixed readable)");
            } else {
                failures++;
                System.err.println("[cli-args] env-profile-sandbox-effect : FAILED (unexpected drop pattern under SANDBOX): see " + dir);
            }
        }
    }

    /** PLANTUML_SECURITY_PROFILE=INSECURE: the knob that lets %getenv read
     *  NON-prefixed names too (hidden under the default profile, cf. the
     *  env-getenv cases where blue-7 stays invisible); parity, plus the
     *  wasm-side proof both probes render. */
    static void caseEnvProfileInsecure() throws Exception {
        Path dir = caseDir("env-profile-insecure");
        Files.writeString(dir.resolve("case.puml"), ENV_SRC);
        List<String> refEnv = new ArrayList<>(ENV_REF);
        refEnv.add("PLANTUML_SECURITY_PROFILE=INSECURE");
        byte[] ref = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", List.of()), List.of(), refEnv);
        byte[] ours = wasmRender(dir, "svg", null,
                ", env: (\"PLANTUML_WASM_TEST\": \"green-42\", \"WASM_STAGE\": \"blue-7\", \"PLANTUML_SECURITY_PROFILE\": \"INSECURE\")");
        compare("env-profile-insecure", ref, ours, dir);
        String s = new String(ours, StandardCharsets.UTF_8);
        synchronized (CliArgsCases.class) {
            total++;
            if (s.contains("green-42") && s.contains("blue-7")) {
                System.out.println("[cli-args] env-profile-insecure-effect : OK (non-plantuml variable readable under INSECURE)");
            } else {
                failures++;
                System.err.println("[cli-args] env-profile-insecure-effect : FAILED (probes absent under INSECURE): see " + dir);
            }
        }
    }

    /** Profile isolation: an INTERNET-profile render then a plain render with
     *  an env var in the same wasm instance; the second must equal its
     *  standalone version (the SecurityUtils profile cache is reset per
     *  render, so %getenv works again). */
    static void caseEnvProfileIsolation() throws Exception {
        Path dir = caseDir("env-profile-isolation");
        Files.writeString(dir.resolve("srcA.puml"), ENV_SRC);
        Files.writeString(dir.resolve("srcB.puml"),
                "@startuml\ntitle [%getenv(\"PLANTUML_WASM_TEST\")]\nCarol -> Dave : profile probe\n@enduml\n");
        String envB = ", env: (\"PLANTUML_WASM_TEST\": \"green-42\")";
        Files.writeString(dir.resolve("mixed.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let a = read(\"/" + rel(dir) + "/srcA.puml\")\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(a, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", env: (\"PLANTUML_SECURITY_PROFILE\": \"INTERNET\")))) <ra>\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\"" + envB + "))) <rb>\n");
        Files.writeString(dir.resolve("solo.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\"" + envB + "))) <rb>\n");
        byte[] mixedB = queryLabel(dir.resolve("mixed.typ"), "<rb>");
        byte[] soloB = queryLabel(dir.resolve("solo.typ"), "<rb>");
        compare("env-profile-isolation", soloB, mixedB, dir);
    }

    /** PLANTUML_ALLOW_JAVASCRIPT_IN_LINK: a javascript: hyperlink is
     *  sanitized by default and kept when the variable allows it; parity for
     *  both values, and the two outputs must differ (the variable ACTED). */
    static void caseEnvJsLink() throws Exception {
        String src = "@startuml\nAlice -> Bob : [[javascript:alert('x') js-link]]\n@enduml\n";
        Path dir = caseDir("env-jslink");
        Files.writeString(dir.resolve("case.puml"), src);
        byte[] refDeny = cliRef(dir, dir.resolve("case.puml"), refArgv("svg", List.of()), List.of());
        byte[] oursDeny = wasmRender(dir, "svg", null, "");
        compare("env-jslink-denied", refDeny, oursDeny, dir);
        Path dir2 = caseDir("env-jslink-allowed");
        Files.writeString(dir2.resolve("case.puml"), src);
        byte[] refAllow = cliRef(dir2, dir2.resolve("case.puml"), refArgv("svg", List.of()), List.of(),
                List.of("PLANTUML_ALLOW_JAVASCRIPT_IN_LINK=true"));
        byte[] oursAllow = wasmRender(dir2, "svg", null,
                ", env: (\"PLANTUML_ALLOW_JAVASCRIPT_IN_LINK\": \"true\")");
        compare("env-jslink-allowed", refAllow, oursAllow, dir2);
        synchronized (CliArgsCases.class) {
            total++;
            if (!java.util.Arrays.equals(oursDeny, oursAllow)) {
                System.out.println("[cli-args] env-jslink-effect : OK (the variable changes the output)");
            } else {
                failures++;
                System.err.println("[cli-args] env-jslink-effect : FAILED (variable without effect): see " + dir2);
            }
        }
    }

    /** Env isolation: a render with env vars then a PLAIN render of another
     *  source in the same wasm instance; the second must equal its standalone
     *  render (EnvSource reset per render). */
    static void caseEnvIsolation() throws Exception {
        Path dir = caseDir("env-isolation");
        Files.writeString(dir.resolve("srcA.puml"), ENV_SRC);
        Files.writeString(dir.resolve("srcB.puml"),
                "@startuml\ntitle [%getenv(\"PLANTUML_WASM_TEST\")]\nCarol -> Dave : plain env probe\n@enduml\n");
        Files.writeString(dir.resolve("mixed.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let a = read(\"/" + rel(dir) + "/srcA.puml\")\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(a, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", env: (\"PLANTUML_WASM_TEST\": \"green-42\")))) <ra>\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale + "\"))) <rb>\n");
        Files.writeString(dir.resolve("solo.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale + "\"))) <rb>\n");
        byte[] mixedB = queryLabel(dir.resolve("mixed.typ"), "<rb>");
        byte[] soloB = queryLabel(dir.resolve("solo.typ"), "<rb>");
        compare("env-isolation", soloB, mixedB, dir);
    }

    /** Refusal paths: render returns 1 with a UTF-8 message (never a trap,
     *  never a diagram); Typst stops and prints it. Assert the marker. */
    static void caseWasmError(String name, String fmt, List<String> flags, String marker) throws Exception {
        caseWasmError(name, fmt, SEQ, flags, marker);
    }

    static void caseWasmError(String name, String fmt, String source, List<String> flags, String marker) throws Exception {
        Path dir = caseDir(name);
        Files.writeString(dir.resolve("case.puml"), source);
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, typSource(dir, "case.puml", fmt, flags, ""));
        String err = ApiByteCases.typstFailure(typ);
        total++;
        if (err != null && err.contains(marker)) {
            System.out.println("[cli-args] " + name + " : OK (return code 1, marker '" + marker + "')");
        } else {
            failures++;
            System.err.println("[cli-args] " + name + " : FAILED (" + (err == null ? "rendered instead of failing"
                    : "marker '" + marker + "' absent") + "): see " + dir);
        }
        Files.writeString(dir.resolve("error.txt"), err == null ? "" : err);
    }

    /** GlobalConfig / config-line isolation: a cli render (skinparam red) then
     *  a PLAIN legacy render of a DIFFERENT source in the same wasm instance;
     *  the second must be byte-identical to its standalone render. */
    static void caseIsolationConfig() throws Exception {
        Path dir = caseDir("isolation-config");
        Files.writeString(dir.resolve("srcA.puml"), "@startuml\nAlice -> Bob : first render\n@enduml\n");
        Files.writeString(dir.resolve("srcB.puml"), "@startuml\nCarol -> Dave : second render\n@enduml\n");
        Files.writeString(dir.resolve("mixed.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let a = read(\"/" + rel(dir) + "/srcA.puml\")\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(a, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", cli: (\"-SbackgroundColor=red\", \"-overwrite\",)))) <ra>\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale + "\"))) <rb>\n");
        Files.writeString(dir.resolve("solo.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale + "\"))) <rb>\n");
        byte[] mixedB = queryLabel(dir.resolve("mixed.typ"), "<rb>");
        byte[] soloB = queryLabel(dir.resolve("solo.typ"), "<rb>");
        compare("isolation-config", soloB, mixedB, dir);
    }

    /** System-property isolation: a cli render posting PLANTUML_LIMIT_SIZE=120
     *  (cropped PNG) then a PLAIN legacy PNG render of a different source; the
     *  second must be byte-identical to its standalone render (property
     *  cleared per render). */
    static void caseIsolationLimit() throws Exception {
        Path dir = caseDir("isolation-limit");
        Files.writeString(dir.resolve("srcA.puml"),
                "@startuml\nAlice -> Bob : a message that stretches the canvas well beyond the cap\n@enduml\n");
        Files.writeString(dir.resolve("srcB.puml"),
                "@startuml\nCarol -> Dave : plain second render staying small\n@enduml\n");
        Files.writeString(dir.resolve("mixed.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let a = read(\"/" + rel(dir) + "/srcA.puml\")\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(a, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", format: \"png\", cli: (\"-charset\", \"UTF-8\",), env: (\"PLANTUML_LIMIT_SIZE\": \"120\")))) <ra>\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", format: \"png\"))) <rb>\n");
        Files.writeString(dir.resolve("solo.typ"), "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let b = read(\"/" + rel(dir) + "/srcB.puml\")\n"
                + "#metadata(array(render-puml(b, date: " + dateArg() + ", locale: \"" + ApiByteCases.locale
                + "\", format: \"png\"))) <rb>\n");
        byte[] mixedB = queryLabel(dir.resolve("mixed.typ"), "<rb>");
        byte[] soloB = queryLabel(dir.resolve("solo.typ"), "<rb>");
        compare("isolation-limit", soloB, mixedB, dir);
    }

    // --- engines -----------------------------------------------------------

    /** CLI-side spelling of the wasm's `format:` blob: the reference CLI has
     *  no format argument, so it receives the equivalent flag: ["--format",
     *  tok] + flags, except eps = ["-teps"] (upstream fromCli collision: the
     *  "eps" token is overwritten by LATEX_DETERMINISTIC, so `--format eps`
     *  selects LaTeX; the wasm side resolves its token internally and is not
     *  affected). */
    static List<String> refArgv(String fmt, List<String> flags) {
        List<String> argv = new ArrayList<>();
        if ("eps".equals(fmt)) {
            argv.add("-teps");
        } else {
            argv.add("--format");
            argv.add(fmtTok(fmt));
        }
        argv.addAll(flags);
        return argv;
    }

    /** render-puml token -> FileFormat.fromCli token (same map as lib.typ). */
    static String fmtTok(String fmt) {
        if ("atxt".equals(fmt)) return "txt";
        if ("braille".equals(fmt)) return "braille-png";
        return fmt;
    }

    /** Reference CLI: pinned jar + font wrapper, cwd = case dir, stdin = puml,
     *  argv = the flag list under test + -pipe. */
    static byte[] cliRef(Path dir, Path puml, List<String> argv, List<String> extraProps) throws Exception {
        return cliRef(dir, puml, argv, extraProps, List.of());
    }

    /** Same, with environment variables set on the subprocess (the CLI-side
     *  counterpart of the `env:` argument). */
    static byte[] cliRef(Path dir, Path puml, List<String> argv, List<String> extraProps,
            List<String> envVars) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(
                "java", "-Djava.awt.headless=true",
                "-Dsun.awt.fontconfig=" + ROOT.resolve(".cache/build/jdk-fontconfig.materialized.properties"),
                "-Dplantuml.now=" + ApiByteCases.testDate,
                "-Duser.language=" + ApiByteCases.lang, "-Duser.country=" + ApiByteCases.country));
        cmd.addAll(extraProps);
        cmd.addAll(List.of(
                "-cp", ROOT.resolve("build-tools/cli-overlay") + ":" + ROOT.resolve("build-tools/wrapper-classes")
                        + ":" + ApiByteCases.JAR,
                "PlantumlFontWrapper"));
        for (String f : new String[]{"DejaVuSans.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans-Oblique.ttf",
                "DejaVuSans-BoldOblique.ttf", "DejaVuSansMono.ttf", "DejaVuSansMono-Bold.ttf",
                "DejaVuSansMono-Oblique.ttf", "DejaVuSansMono-BoldOblique.ttf"}) {
            cmd.add("--font"); cmd.add(ROOT.resolve("tests/fonts/" + f).toString());
        }
        cmd.addAll(argv);
        cmd.add("-pipe");
        List<String> envs = new ArrayList<>(envVars);
        envs.add("FONTCONFIG_FILE=" + ROOT.resolve("tests/fonts.conf"));
        return ApiByteCases.exec(cmd, dir, Files.readAllBytes(puml),
                envs.toArray(new String[0]));
    }

    static byte[] wasmRender(Path dir, String fmt, List<String> flags) throws Exception {
        return wasmRender(dir, fmt, flags, "");
    }

    static byte[] wasmRender(Path dir, String fmt, List<String> flags, String extraArgs) throws Exception {
        Path typ = dir.resolve("case.typ");
        Files.writeString(typ, typSource(dir, "case.puml", fmt, flags, extraArgs));
        return typstQuery(typ);
    }

    static String typSource(Path dir, String pumlName, String fmt, List<String> flags, String extraArgs) {
        StringBuilder cliArg = new StringBuilder();
        if (flags != null) {
            cliArg.append(", cli: (");
            for (String f : flags)
                cliArg.append('"').append(f.replace("\\", "\\\\").replace("\"", "\\\"")).append("\", ");
            cliArg.append(')');
        }
        return "#import \"/examples/typst/lib.typ\": render-puml\n"
                + "#let src = read(\"/" + rel(dir) + "/" + pumlName + "\")\n"
                + "#metadata(array(render-puml(src, date: " + dateArg() + ", locale: \""
                + ApiByteCases.locale + "\", format: \"" + fmt + "\"" + cliArg + extraArgs + "))) <bytes>\n";
    }

    static byte[] typstQuery(Path typ) throws Exception {
        return queryLabel(typ, "<bytes>");
    }

    static byte[] queryLabel(Path typ, String label) throws Exception {
        return ApiByteCases.decodeJsonBytes(ApiByteCases.exec(List.of("typst", "eval",
                "--root", ROOT.toString(), "--input", ApiByteCases.WASM_INPUT,
                "--font-path", ROOT.resolve("tests/fonts").toString(),
                "--in", typ.toString(), ApiByteCases.values(label)), null, null));
    }

    static String dateArg() {
        return "\"" + (ApiByteCases.testDate.isEmpty() ? "1970-01-01" : ApiByteCases.testDate) + "\"";
    }

    static synchronized void compare(String name, byte[] ref, byte[] ours, Path dir) throws IOException {
        total++;
        Files.write(dir.resolve("ref.svg"), ref);
        Files.write(dir.resolve("ours.svg"), ours);
        if (java.util.Arrays.equals(ref, ours)) {
            System.out.println("[cli-args] " + name + " : BYTE-IDENTICAL (" + ref.length + " bytes)");
            return;
        }
        failures++;
        int i = 0;
        while (i < Math.min(ref.length, ours.length) && ref[i] == ours[i]) i++;
        System.err.println("[cli-args] " + name + " : DIFFERS (ref " + ref.length + " B, ours "
                + ours.length + " B, first gap at offset " + i + "): see " + dir);
    }

    static Path caseDir(String name) throws IOException {
        Path dir = CASES.resolve(name);
        Files.createDirectories(dir);
        return dir;
    }

    static String rel(Path dir) { return dir.toString(); }
}
