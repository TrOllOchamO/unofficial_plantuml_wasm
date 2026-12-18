// PROVENANCE: home-grown code. Category: GLUE.
package org.plantumlwasm;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;

import org.teavm.interop.Address;
import org.teavm.interop.Export;
import org.teavm.interop.Import;

import net.sourceforge.plantuml.FileFormat;
import net.sourceforge.plantuml.FileFormatOption;
import net.sourceforge.plantuml.core.Diagram;
import net.sourceforge.plantuml.klimt.color.ColorMapper;

/**
 * The module's <b>pure</b> WASM entry point (wasm-minimal-protocol ABI).
 * All input arrives as arguments - no global state persists between calls.
 *
 * <p><b>Category: GLUE</b> (see {@code ARCHITECTURE.md}). This file is our
 * own code; it must stay as thin as possible and delegate all rendering to
 * upstream via the <em>same</em> call as the CLI:
 * {@code diagram.exportDiagram(os, 0, ffo)}.
 *
 * <p>Build dependencies:
 * <ul>
 *   <li>surgical ASM patches neutralizing the
 *       {@code if (TeaVM.isTeaVM()) throw} guards in
 *       {@code ImageBuilder.createUGraphic} and {@code BlockUml.getDiagram}
 *       (instead of the previous project's shadows);</li>
 *   <li>font-metrics glue (StringBounder backed by a TTF reader);</li>
 *   <li>minimal DOM/XML shim for {@code SvgGraphics.createXml}.</li>
 * </ul>
 */
public final class WasmEntry {

    private WasmEntry() {}

    public static void main(String[] args) {}

    /** Default locale at module load: restored when the `locale` argument is
     *  empty, so consecutive renders (reused wasm memory) do not inherit a
     *  previous call's locale. */
    private static final java.util.Locale INITIAL_LOCALE = java.util.Locale.getDefault();

    /** Applies a BCP-47 tag as the JVM default locale. The TeaVM classlib
     *  lacks {@code Locale.forLanguageTag()}: we parse the tag by hand
     *  (language[-COUNTRY[-variant]]; '-' or '_' separator). Empty/blank tag
     *  -> restores the build default. */
    private static void applyLocale(String tag) {
        if (tag == null || tag.trim().isEmpty()) {
            java.util.Locale.setDefault(INITIAL_LOCALE);
            return;
        }
        final String[] parts = tag.trim().split("[-_]");
        final String lang = parts[0];
        final String country = parts.length > 1 ? parts[1] : "";
        final String variant = parts.length > 2 ? parts[2] : "";
        java.util.Locale.setDefault(new java.util.Locale(lang, country, variant));
    }

    // --- wasm-minimal-protocol ABI (module typst_env) ----------------------
    @Import(name = "wasm_minimal_protocol_write_args_to_buffer", module = "typst_env")
    static native void writeArgsToBuffer(int ptr);

    @Import(name = "wasm_minimal_protocol_send_result_to_host", module = "typst_env")
    static native void sendResultToHost(int ptr, int len);

    /**
     * ABI signature shared with {@code examples/typst/lib.typ}. Blobs are concatenated
     * in the order of the lengths: source, now, <b>resources</b> (one keymap
     * standing for the CLI's disk/network: includes, images and theme files
     * resolve there by the reference as written), fonts, seeds, locale,
     * format, <b>cli</b>, <b>env</b> (a keymap served by EnvSource to every
     * System.getenv site of the jar; the raster cap travels there as
     * PLANTUML_LIMIT_SIZE, no dedicated blob). The {@code format}
     * blob (9th) is a short UTF-8 token naming the output format ({@code
     * "svg"} default when empty, {@code "png"}, {@code "atxt"}, {@code
     * "utxt"}, {@code "eps"}, {@code "latex"}, {@code "vdx"}, {@code "html5"},
     * {@code "braille"}, {@code "pdf"}, {@code "xmi"}, {@code "scxml"},
     * {@code "graphml"}). The {@code cli} blob (11th, fontlist encoding: one
     * UTF-8 string per argv entry) routes the render through the upstream CLI
     * parser when non-empty; the format blob still arrives and applies UNLESS
     * the argv itself selects a format ({@code --format}/{@code -t*} flags),
     * in which case the explicit argv choice wins (cf. renderViaCli).
     * Returns 0 when the result is the output in the requested format (a
     * PlantUML error diagram included, as the CLI writes one), 1 when the
     * module itself fails (format not compiled, malformed argument, CLI
     * action flag, internal error): the result is then a UTF-8 message, the
     * wasm-minimal-protocol convention (Typst raises it as an error).
     */
    @Export(name = "render")
    public static int render(int srcLen, int nowLen, int resLen, int fontLen,
                             int seedLen, int localeLen,
                             int fmtLen, int cliLen, int envLen) {
        // Every failure, argument decoding included, is a return code, never
        // a trap: an exception escaping the export would abort the host call.
        try {
            return renderArgs(srcLen, nowLen, resLen, fontLen, seedLen, localeLen, fmtLen, cliLen, envLen);
        } catch (Throwable t) {
            return fail(errorMessage(t, "arguments"));
        }
    }

    private static int renderArgs(int srcLen, int nowLen, int resLen, int fontLen,
                                  int seedLen, int localeLen,
                                  int fmtLen, int cliLen, int envLen) {
        final int total = srcLen + nowLen + resLen + fontLen + seedLen + localeLen + fmtLen + cliLen + envLen;
        final byte[] all = new byte[total];
        writeArgsToBuffer(Address.ofData(all).toInt());
        final String source = new String(all, 0, srcLen, StandardCharsets.UTF_8);
        if (source.startsWith("PROBE:")) {   // WasmDiff differential harness: PROBE:name\n<input>
            final int nl = source.indexOf('\n');
            final String pname = (nl < 0 ? source.substring(6) : source.substring(6, nl)).trim();
            final String pin = nl < 0 ? "" : source.substring(nl + 1);
            final byte[] pout = org.plantumlwasm.probe.Probes.run(pname, pin)
                    .getBytes(StandardCharsets.UTF_8);
            sendResultToHost(Address.ofData(pout).toInt(), pout.length);
            return 0;
        }
        // Raw source bytes survive next to the UTF-8 decode: the cli path
        // re-decodes them when argv carries -charset (the host sends bytes
        // as-is, so a latin-1 file read with `encoding: none` reaches us
        // undamaged, exactly like the CLI reading a file or stdin).
        final byte[] rawSrc = java.util.Arrays.copyOfRange(all, 0, srcLen);
        // `format` blob: short string right after the locale blob.
        final int fmtOff = srcLen + nowLen + resLen + fontLen + seedLen + localeLen;
        final String fmtStr = fmtLen > 0
                ? new String(all, fmtOff, fmtLen, StandardCharsets.UTF_8).trim().toLowerCase()
                : "";
        // `env` blob (9th, last): name->value keymap served by EnvSource to
        // EVERY System.getenv site of the jar (rewritten by PatchEnvCalls: the
        // %getenv builtin, SecurityUtils.getenv, getenvImageLimit for
        // PLANTUML_LIMIT_SIZE: there is NO LONGER a dedicated limit-size
        // argument, the raster cap goes through this dict or a define on the
        // cli channel, like on the CLI). Empty blob -> reset (wasm memory
        // reused between renders).
        // Values decoded UTF-8 (the keymap carries bytes).
        final int envOff = fmtOff + fmtLen + cliLen;
        final byte[] envBlob = new byte[envLen];
        System.arraycopy(all, envOff, envBlob, 0, envLen);
        final java.util.Map<String, byte[]> envRaw =
                org.plantumlwasm.runtime.UserResources.parseKeymap(envBlob);
        final java.util.Map<String, String> envMap = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, byte[]> e : envRaw.entrySet())
            envMap.put(e.getKey(), new String(e.getValue(), StandardCharsets.UTF_8));
        org.plantumlwasm.runtime.EnvSource.configure(envMap);
        // Blank slate for the profile cache: SecurityUtils lazily caches the
        // PLANTUML_SECURITY_PROFILE lookup in its `current` static (made
        // public by PatchEnvCalls); without the reset a profile set by one
        // render would leak into the next in the reused wasm memory.
        net.sourceforge.plantuml.security.SecurityUtils.current = null;
        // `now` blob: ISO string (date / datetime) right after the source.
        final String nowStr = nowLen > 0
                ? new String(all, srcLen, nowLen, StandardCharsets.UTF_8)
                : "";
        // Pins the clock seen by EVERY wall-clock site of the wasm-compiled jar
        // (System.currentTimeMillis / LocalDate.now / LocalDateTime.now /
        // Instant.now / new Date), redirected to ClockSource by
        // PatchClockCalls at build. This single configure() drives them all -
        // %now, %date, Gantt's `today` line. ms == 0 (empty now:) =>
        // "unconfigure" -> fall back to the real clock (under TeaVM-WASI
        // clock_time_get is stubbed -> 0, hence a deterministic render pinned at
        // epoch 1970-01-01).
        org.plantumlwasm.runtime.ClockSource.configure(parseIsoToMs(nowStr));

        // `locale` blob: BCP-47 tag (second-to-last blob). Drives Locale.getDefault(),
        // which upstream reads via `new SimpleDateFormat(fmt)` for the textual fields of
        // %date(fmt) (EEEE day, MMMM month, a am/pm). The CLDR data is bundled at
        // build (pom java.util.Locale.available) => setDefault suffices, no loading
        // per call. Empty tag -> restores the build default (consecutive
        // renders deterministic in the reused wasm memory). NB: the in-source
        // `language` directive (gantt) stays independent of this argument.
        final int localeOff = srcLen + nowLen + resLen + fontLen + seedLen;
        final String localeStr = localeLen > 0
                ? new String(all, localeOff, localeLen, StandardCharsets.UTF_8)
                : "";
        applyLocale(localeStr);

        // `resources` blob (3rd): THE file system/network as seen by the
        // diagram, a single reference-as-written->bytes keymap (paths AND
        // URLs). The three shadow consumers stay unchanged and byte-proven,
        // only their entry points target the unified map: INCLUDES
        // (EaterInclude+PathSystem, <USER:...> marker) and IMAGES (AtomImg,
        // gated feature.embed.images: OFF => folded branch, tree-shaken
        // subgraph) ARE the map; THEMES (ThemeUtils, key = bare name) is
        // DERIVED from the `puml-theme-NAME.puml` entries, the exact file
        // name the CLI would resolve in its cwd.
        org.plantumlwasm.runtime.UserResources.reset();
        final int resOff = srcLen + nowLen;
        final byte[] resBlob = new byte[resLen];
        System.arraycopy(all, resOff, resBlob, 0, resLen);
        final java.util.Map<String, byte[]> resources =
                org.plantumlwasm.runtime.UserResources.parseKeymap(resBlob);
        org.plantumlwasm.runtime.UserResources.INCLUDES = resources;
        if (org.plantumlwasm.config.BuildConfig.EMBED_IMAGES)
            org.plantumlwasm.runtime.UserResources.IMAGES = resources;
        // Two accepted spellings for a theme entry, no naming convention to
        // learn: the bare name as written in the source ("corpo") OR the
        // theme's own file name ("puml-theme-corpo.puml", what the CLI reads
        // in its cwd). The derived bare name wins on collision (the explicit
        // file name is the more specific claim).
        final java.util.Map<String, byte[]> themes = new java.util.LinkedHashMap<>(resources);
        for (java.util.Map.Entry<String, byte[]> e : resources.entrySet()) {
            final String k = e.getKey();
            if (k.startsWith("puml-theme-") && k.endsWith(".puml"))
                themes.put(k.substring("puml-theme-".length(), k.length() - ".puml".length()),
                        e.getValue());
        }
        org.plantumlwasm.runtime.UserResources.THEMES = themes;

        // `fonts` blob (4th): user TTFs -> FontMetricsEmbed.applyUserFonts
        // (family + style auto-detected from the name/OS2 tables, like AWT on
        // the CLI). METRICS path (SVG); the raster/outline paths (PNG/EPS/
        // circled-char) stay on the built-in faces. Empty blob -> reset
        // (wasm memory reused between renders); complete no-op while the
        // argument is never used (caches intact).
        final int fontOff = resOff + resLen;
        final byte[] fontBlob = new byte[fontLen];
        System.arraycopy(all, fontOff, fontBlob, 0, fontLen);
        // The font files embedded by the configuration (UserFontData) join
        // the host's, after them: for the same family and style the host's
        // font wins (first one wins in applyUserFonts).
        java.util.List<byte[]> userFonts = org.plantumlwasm.runtime.UserResources.parseFontList(fontBlob);
        if (!org.plantumlwasm.embed.UserFontData.fonts().isEmpty()) {
            userFonts = new java.util.ArrayList<>(userFonts == null ? java.util.List.of() : userFonts);
            userFonts.addAll(org.plantumlwasm.embed.UserFontData.fonts());
        }
        org.plantumlwasm.shim.font.FontMetricsEmbed.applyUserFonts(userFonts);

        // `seeds` blob (7th): seed rotation for every `new Random()` site
        // of the jar (rewritten to SeedSource.next() by PatchRandomCalls at build -
        // %random, PSystemError pixel, SudokuDLX). Empty blob -> configure(null) =
        // no-op (default rotation, the SAME as the patched reference CLI).
        // reset() on EVERY render: two consecutive renders in the same wasm
        // memory start at counter=0 (parity with a one-shot CLI).
        final int seedOff = fontOff + fontLen;
        final byte[] seedBlob = new byte[seedLen];
        System.arraycopy(all, seedOff, seedBlob, 0, seedLen);
        org.plantumlwasm.runtime.SeedSource.configure(
                org.plantumlwasm.runtime.UserResources.parseSeeds(seedBlob));
        org.plantumlwasm.runtime.SeedSource.reset();

        // Blob `cli` (11th, last): list of argv strings (fontlist encoding),
        // routed through the upstream CLI parser (CliParsed.parse + CliOptions,
        // cf. patches/MANIFEST.md cli-args-wasm) when non-empty. The format
        // and limit-size blobs keep arriving unchanged; renderViaCli lets an
        // explicit argv choice (--format/-t* flag, -DPLANTUML_LIMIT_SIZE
        // define) override them, asking the parser itself rather than
        // duplicating flag knowledge host-side.
        final int cliOff = fmtOff + fmtLen;
        final byte[] cliBlob = new byte[cliLen];
        System.arraycopy(all, cliOff, cliBlob, 0, cliLen);
        // parseFontList returns NULL (not an empty list) for count == 0.
        final java.util.List<byte[]> argvBytes =
                org.plantumlwasm.runtime.UserResources.parseFontList(cliBlob);
        if (argvBytes != null && !argvBytes.isEmpty()) {
            byte[] cliOut;
            try {
                final String[] argv = new String[argvBytes.size()];
                for (int i = 0; i < argv.length; i++)
                    argv[i] = new String(argvBytes.get(i), StandardCharsets.UTF_8);
                cliOut = renderViaCli(source, rawSrc, argv, fmtStr);
            } catch (Throwable t) {
                return fail(errorMessage(t, cliPhase));
            }
            sendResultToHost(Address.ofData(cliOut).toInt(), cliOut.length);
            return 0;
        }

        byte[] out;
        try {
            // Resolves the requested format -> FileFormat. CLEANLY refuses (return
            // code 1 and a message, no trap) an uncompiled format: its driver
            // was tree-shaken at build by PatchFormatKeep, so the export
            // would hit the rewritten switch's UnsupportedOperationException.
            final FileFormat ff = resolveFormat(fmtStr);
            // Typst reuses the WASM memory between calls: we start clean.
            System.gc();
            final Diagram diagram = buildDiagram(source);
            // 1.2026.6: ColorMapper.TEAVM split into TEAVM_LIGHT/TEAVM_DARK;
            // TEAVM_LIGHT is the direct successor (light theme = CLI default).
            final FileFormatOption ffo = new FileFormatOption(ff)
                    .withColorMapper(ColorMapper.TEAVM_LIGHT);
            // Embedded sub-diagrams: rendered in THIS format (see EmbedFormat).
            org.plantumlwasm.runtime.EmbedFormat.CURRENT = ff;
            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            // The SAME call as the CLI: exportDiagram -> ImageBuilder ->
            // UGraphic<Fmt>. Gives native title/header/footer/caption.
            diagram.exportDiagram(baos, 0, ffo);
            out = baos.toByteArray();
        } catch (Throwable t) {
            return fail(errorMessage(t, ""));
        }
        byte[] dg = Diag.drain();
        if (dg != null) {
            byte[] merged = new byte[dg.length + out.length];
            System.arraycopy(dg, 0, merged, 0, dg.length);
            System.arraycopy(out, 0, merged, dg.length, out.length);
            out = merged;
        }
        sendResultToHost(Address.ofData(out).toInt(), out.length);
        return 0;
    }

    /**
     * Renders through the upstream CLI machinery. The SAME consumption as
     * {@code Run}/pipe mode: {@code getConfig()} (the assembled config lines
     * of {@code -S}/{@code -P}/{@code -config}/{@code -I}/{@code --theme}),
     * {@code getDefaultDefines()} ({@code -D}, {@code -filename}),
     * {@code getFileFormatOption()} ({@code --format}, {@code -darkmode},
     * {@code -nometadata}, {@code -debugsvek}) and {@code getImageIndex()}
     * ({@code -pipeimageindex}, `newpage` pages). Only the ColorMapper is
     * adapted: the CLI mappers are swapped for their TeaVM twins (TEAVM_DARK
     * for dark mode, TEAVM_LIGHT otherwise; both pairs are behaviourally
     * identical, the twins exist for TeaVM constant-folding), like the legacy
     * path. Formats are gated on the {@code feature.format.*} axes via
     * {@link #requireCompiled}.
     */
    /** Breadcrumb naming the step a cli-path failure happened in; prefixed to
     *  the error message so a host-side report localizes the fault (the wasm
     *  runtime has no stack traces). */
    private static String cliPhase = "";

    private static byte[] renderViaCli(String source, byte[] rawSrc, String[] argv, String fmtStr) throws Exception {
        // Typst reuses the wasm memory across renders: undo the System property
        // a previous render's -DPLANTUML_LIMIT_SIZE define posted through the
        // CliOptions constructor, so each render parses from the same blank
        // slate as a one-shot CLI process. getProperty FIRST: the TeaVM
        // properties table is lazily created and a bare clearProperty on the
        // untouched table NPEs (and a throw from that classlib frame corrupts
        // the instance for the NEXT render, shadow-stack EH). GlobalConfig
        // needs no reset: flag actions (-overwrite/-verbose/...) only run via
        // triggerNonImmediateCliAction, which this path never calls.
        cliPhase = "reset-property";
        if (System.getProperty("PLANTUML_LIMIT_SIZE") != null)
            System.clearProperty("PLANTUML_LIMIT_SIZE");

        cliPhase = "parse";
        final net.sourceforge.plantuml.cli.CliOptions cli =
                new net.sourceforge.plantuml.cli.CliOptions(argv);
        // Immediate actions (-version, -help, -gui, ...) print/exit in the CLI
        // process; there is no meaningful equivalent for an in-memory render.
        cliPhase = "action-check";
        if (cli.flags.getImmediateAction() != null)
            throw new Refusal(
                    "CLI action flags such as -version or -help are not supported: they act instead of drawing");
        // -charset: the CLI decodes its input (file or stdin) with this
        // charset (Run reads getString(CHARSET), default UTF-8). The host
        // sends the source bytes untouched, so the same decode happens here
        // from the raw blob. UTF-8 (the default) re-decodes to the identical
        // string; an unknown charset name throws like the CLI.
        cliPhase = "charset";
        final String cs = cli.getString(net.sourceforge.plantuml.cli.CliFlag.CHARSET);
        if (cs != null && !cs.isEmpty())
            source = decodeCharset(rawSrc, cs);
        cliPhase = "format-option";
        // The `format:` argument applies UNLESS the user's argv itself selects
        // a format (`--format` or a `-t*` flag): the parser is asked directly
        // (the same two slots getFileFormatOption consults), so no flag
        // knowledge is duplicated host-side. Explicit user choice wins; the
        // implicit CLI default (PNG when no flag at all) never kicks in, since
        // a Typst document wants the `format:` default (svg) in that case.
        final FileFormatOption base = cli.getFileFormatOption();
        final boolean explicitFormat =
                cli.flags.getString(net.sourceforge.plantuml.cli.CliFlag.FORMAT) != null
                || cli.flags.getFromType(FileFormat.class) != null;
        final FileFormat ff = explicitFormat ? base.getFileFormat() : resolveFormat(fmtStr);
        requireCompiled(ff);
        final ColorMapper mapper = base.getColorMapper() == ColorMapper.DARK_MODE
                ? ColorMapper.TEAVM_DARK
                : ColorMapper.TEAVM_LIGHT;
        final FileFormatOption ffo = new FileFormatOption(ff).withColorMapper(mapper);
        ffo.setDebugSvek(base.isDebugSvek());
        if (!base.isWithMetadata())
            ffo.hideMetadata();
        // No ThreadLocal cap to manage: the raster cap flows through the
        // upstream property-then-env order (a -DPLANTUML_LIMIT_SIZE define
        // posted the property in the CliOptions constructor; the env: dict is
        // read at the same sites the CLI reads the process environment).
        System.gc();
        cliPhase = "preprocess";
        final net.sourceforge.plantuml.SourceStringReader reader =
                new net.sourceforge.plantuml.SourceStringReader(
                        cli.getDefaultDefines(), source, cli.getConfig());
        final java.util.List<net.sourceforge.plantuml.BlockUml> blocks = reader.getBlocks();
        final net.sourceforge.plantuml.BlockUml block = blocks.isEmpty() ? null : blocks.get(0);
        final Diagram diagram = block == null ? emptyDiagram() : block.getDiagram();
        cliPhase = "export";
        // Embedded sub-diagrams: rendered in THIS format (see EmbedFormat).
        org.plantumlwasm.runtime.EmbedFormat.CURRENT = ff;
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        diagram.exportDiagram(baos, cli.getImageIndex(), ffo);
        return baos.toByteArray();
    }

    /**
     * Gate for the CLI path: maps every {@link FileFormat} a flag can select
     * onto its {@code feature.format.*} build axis and refuses cleanly (error
     * SVG, not the raw UnsupportedOperationException of the PatchFormatKeep
     * switch) when the driver is not compiled. Variants ride their parent
     * axis: EPS_TEXT with eps, BASE64 with png (base64-wrapped PNG),
     * LATEX_NO_PREAMBLE with latex, XMI_* with xmi. Formats no CLI flag
     * should reach (RAW, NULL, DEBUG, PREPROC, OBFUSCATE, HTML legacy, ...)
     * fall through to a refusal.
     */
    private static void requireCompiled(FileFormat ff) {
        // Name comparison instead of an enum switch: same preventive choice as
        // PatchFormatKeep (enum GETSTATIC under lazy classinit has a known
        // TeaVM-WASI miscompile precedent, cf. cluster-drawu-enum).
        final String n = ff.name();
        final boolean ok;
        if (n.equals("SVG") || n.equals("SVG_DETERMINISTIC"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_SVG;
        else if (n.equals("PNG") || n.equals("BASE64"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_PNG;
        else if (n.equals("ATXT"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_ATXT;
        else if (n.equals("UTXT"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_UTXT;
        else if (n.equals("EPS") || n.equals("EPS_TEXT"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_EPS;
        else if (n.equals("LATEX") || n.equals("LATEX_NO_PREAMBLE"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_LATEX;
        else if (n.equals("VDX"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_VDX;
        else if (n.equals("HTML5"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_HTML5;
        else if (n.equals("BRAILLE_PNG"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_BRAILLE;
        else if (n.equals("PDF"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_PDF;
        else if (n.startsWith("XMI_"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_XMI;
        else if (n.equals("SCXML"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_SCXML;
        else if (n.equals("GRAPHML"))
            ok = org.plantumlwasm.config.BuildConfig.FORMAT_GRAPHML;
        else
            ok = false;
        if (!ok)
            throw new Refusal("output format '" + n
                    + "' not compiled in this build");
    }

    /** The module refuses the arguments: an output format unknown or not
     *  compiled into this build ({@code feature.format.<fmt>} axis OFF =>
     *  tree-shaken driver), or a CLI action flag. Handed back by
     *  {@link #fail} with its message alone (return code 1), never a trap:
     *  the message is for the user, who has nothing to debug. */
    static final class Refusal extends RuntimeException {
        Refusal(String msg) { super(msg); }
    }

    /**
     * Maps the wire token ({@code "svg"}/{@code "png"}/...) to the upstream
     * {@link FileFormat}, CHECKING that the {@code feature.format.<fmt>}
     * axis is compiled ({@link
     * org.plantumlwasm.config.BuildConfig}). Empty token => {@code "svg"}
     * (backward compat). Unknown token or uncompiled format => {@link
     * Refusal} (clean refusal, no trap: the driver was
     * removed from the wasm by PatchFormatKeep, the export would trap
     * otherwise).
     *
     * <p>The {@code BuildConfig.FORMAT_*} booleans are {@code static final}:
     * TeaVM folds them, so the branches guarding an OFF format become
     * dead/elided branches (consistent with the driver tree-shaking).
     */
    static FileFormat resolveFormat(String token) {
        final String t = (token == null || token.isEmpty()) ? "svg" : token;
        switch (t) {
            case "svg":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_SVG,     t, FileFormat.SVG);
            case "png":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_PNG,     t, FileFormat.PNG);
            case "atxt":    return require(org.plantumlwasm.config.BuildConfig.FORMAT_ATXT,    t, FileFormat.ATXT);
            case "utxt":    return require(org.plantumlwasm.config.BuildConfig.FORMAT_UTXT,    t, FileFormat.UTXT);
            case "eps":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_EPS,     t, FileFormat.EPS);
            case "eps-text": return require(org.plantumlwasm.config.BuildConfig.FORMAT_EPS,    t, FileFormat.EPS_TEXT);
            case "latex":   return require(org.plantumlwasm.config.BuildConfig.FORMAT_LATEX,   t, FileFormat.LATEX);
            case "latex-no-preamble":
                            return require(org.plantumlwasm.config.BuildConfig.FORMAT_LATEX,   t, FileFormat.LATEX_NO_PREAMBLE);
            case "vdx":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_VDX,     t, FileFormat.VDX);
            case "html5":   return require(org.plantumlwasm.config.BuildConfig.FORMAT_HTML5,   t, FileFormat.HTML5);
            case "braille": return require(org.plantumlwasm.config.BuildConfig.FORMAT_BRAILLE, t, FileFormat.BRAILLE_PNG);
            case "base64":  return require(org.plantumlwasm.config.BuildConfig.FORMAT_PNG,     t, FileFormat.BASE64);
            case "pdf":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_PDF,     t, FileFormat.PDF);
            case "xmi":     return require(org.plantumlwasm.config.BuildConfig.FORMAT_XMI,     t, FileFormat.XMI_STANDARD);
            case "xmi-argo": return require(org.plantumlwasm.config.BuildConfig.FORMAT_XMI,    t, FileFormat.XMI_ARGO);
            case "xmi-star": return require(org.plantumlwasm.config.BuildConfig.FORMAT_XMI,    t, FileFormat.XMI_STAR);
            case "xmi-custom": return require(org.plantumlwasm.config.BuildConfig.FORMAT_XMI,  t, FileFormat.XMI_CUSTOM);
            case "xmi-script": return require(org.plantumlwasm.config.BuildConfig.FORMAT_XMI,  t, FileFormat.XMI_SCRIPT);
            case "scxml":   return require(org.plantumlwasm.config.BuildConfig.FORMAT_SCXML,   t, FileFormat.SCXML);
            case "graphml": return require(org.plantumlwasm.config.BuildConfig.FORMAT_GRAPHML, t, FileFormat.GRAPHML);
            default:
                throw new Refusal("unknown output format '" + t + "'");
        }
    }

    private static FileFormat require(boolean compiled, String token, FileFormat ff) {
        if (!compiled)
            throw new Refusal("output format '" + token
                    + "' not compiled in this build (feature.format." + axis(token) + "=false)");
        return ff;
    }

    /** The feature.format axis a format token belongs to. */
    private static String axis(String token) {
        if (token.equals("base64")) return "png";
        final int dash = token.indexOf('-');
        return dash < 0 ? token : token.substring(0, dash);
    }

    /**
     * Builds the {@link Diagram} from the source through the preprocessor
     * upstream ({@code SourceStringReader} -> {@code BlockUml.getDiagram} ->
     * {@code PSystemBuilder}). The TeaVM guard in {@code getDiagram} is
     * neutralized by an ASM patch (see {@code patches/plantuml/}). v1 does
     * not handle multi-diagram sources: only the first block is taken.
     */
    private static Diagram buildDiagram(String source) {
        net.sourceforge.plantuml.BlockUml block = null;
        try {
            final net.sourceforge.plantuml.SourceStringReader reader =
                    new net.sourceforge.plantuml.SourceStringReader(source);
            final java.util.List<net.sourceforge.plantuml.BlockUml> blocks = reader.getBlocks();
            block = blocks.isEmpty() ? null : blocks.get(0);
        } catch (Throwable t) {
            block = null;
        }
        if (block == null)
            return emptyDiagram();
        return block.getDiagram();
    }

    private static Diagram emptyDiagram() {
        final net.sourceforge.plantuml.core.UmlSource empty =
                net.sourceforge.plantuml.core.UmlSource.create(
                        Collections.<net.sourceforge.plantuml.text.StringLocated>singletonList(
                                new net.sourceforge.plantuml.text.StringLocated(
                                        "", new net.sourceforge.plantuml.utils.LineLocationImpl("string", null))),
                        false);
        return new net.sourceforge.plantuml.error.PSystemUnsupported(
                empty, new net.sourceforge.plantuml.preproc.PreprocessingArtifact());
    }

    private static final long MS_PER_DAY = 24L * 3600L * 1000L;

    /**
     * Parses an ISO 8601 string (date / datetime) into epoch ms. Empty /
     * null / unparseable -> 0L (default behavior, free clock). Attempts in
     * order: {@code Instant.parse} (offset / Z required), {@code
     * LocalDateTime.parse} (no offset, UTC assumed), {@code LocalDate.parse}
     * (date only, midnight UTC). We avoid {@code LocalDateTime.toInstant}
     * and {@code LocalDate.atStartOfDay().toInstant} (NPE under TeaVM-WASI)
     * in favor of {@code toEpochDay()} / {@code toEpochSecond(ZoneOffset)}.
     * Taken verbatim from the ref's {@code PlantumlPlugin.parseIsoToMs}.
     */
    /** -charset resolution, FULL JDK coverage: the TeaVM classlib charsets
     *  first (UTF-8/16*, ISO-8859-1, ASCII), then the tables GENERATED by
     *  the build JDK (CharsetTables over CharsetData: single-byte and
     *  stateless multi-byte), then the VERBATIM-PORTED OpenJDK stateful
     *  decoders (PortedCharsets: ISO-2022-*, SI/SO EBCDIC, JISAutoDetect,
     *  UTF-32/BOM sniffers). Unknown names throw like the CLI
     *  (UnsupportedCharsetException path). */
    static String decodeCharset(byte[] raw, String cs) {
        try {
            return new String(raw, java.nio.charset.Charset.forName(cs));
        } catch (Exception teavmUnknown) {
            final String decoded = org.plantumlwasm.runtime.CharsetTables.decode(raw, cs);
            if (decoded != null) return decoded;
            final String ported = org.plantumlwasm.embed.PortedCharsets.decode(raw, cs);
            if (ported != null) return ported;
            throw new IllegalArgumentException(
                    org.plantumlwasm.runtime.CharsetTables.unsupportedReason(cs), teavmUnknown);
        }
    }

    static long parseIsoToMs(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try {
            return Instant.parse(s).toEpochMilli();
        } catch (Exception ignore) { /* fall through */ }
        try {
            LocalDateTime dt = LocalDateTime.parse(s);
            long sec = dt.toEpochSecond(ZoneOffset.UTC);
            return sec * 1000L + dt.getNano() / 1_000_000L;
        } catch (Exception ignore) { /* fall through */ }
        try {
            return LocalDate.parse(s).toEpochDay() * MS_PER_DAY;
        } catch (Exception ignore) { /* fall through */ }
        return 0L;
    }

    /** Hands back a module failure: its message as UTF-8, return code 1. */
    private static int fail(String message) {
        final byte[] b = message.getBytes(StandardCharsets.UTF_8);
        sendResultToHost(Address.ofData(b).toInt(), b.length);
        return 1;
    }

    private static String errorMessage(Throwable t, String phase) {
        if (t instanceof Refusal) return t.getMessage();
        return (phase.isEmpty() ? "" : "[" + phase + "] ")
                + t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
