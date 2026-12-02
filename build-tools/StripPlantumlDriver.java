// PROVENANCE: home-grown tool. Category: GLUE (build). Source-launch from the project root:
// `java build-tools/StripPlantumlDriver.java <pristine.jar> <out.jar> [~41 flags]`.
//
// Produces a "patched" PlantUML jar from the PRISTINE Maven Central jar
// (never edited in place): (1) removes the JS-only classes (@JSBody/@JSObject,
// host JS imports that do not exist under WASI) + conditional strips (atxt/utxt,
// openiconic, gantt, stdlib, emoji, i18n, images) via `zip -dq`; (2) compiles
// (with cache) then runs the ASM surgeons (PatchTeaVmGuards, ...) with the
// -D feature gates derived from the flags. Behavior identical to the old .sh (the
// patched jar is validated downstream by the byte-identical RENDER, see MeasureAll.java).
//
// The positional args are EXACTLY the .sh ones ($1=pristine, $2=out,
// $3.. = feature.factory.*/format.*/embed.* with their defaults). Idempotent:
// always recreates <out> from the pristine jar.

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class StripPlantumlDriver {

    // cwd = project root (source-launch). The ASM patchers live in
    // patches/plantuml/ (PATCH category, traceability rule), compiled there
    // (gitignored .class cache) and run with that folder on the classpath.
    static final String HERE = "patches/plantuml";
    static String OUT;                              // output jar (then patched in place)
    static String asmCp;                            // ASM 9.8 classpath

    // Flags (positions = $3.. of the old .sh)
    static boolean facSequence, facActivity, facState, facMindmap, facWbs, facTiming,
        facNwdiag, facSalt, facEbnf, facRegex, facClass, facObject, facComponent,
        facDeployment, facUsecase, facEr, facJson, facYaml, facChart, facActivityLegacy,
        facArchimate, facGantt;
    static boolean facMisc;
    static boolean facBoard, facBpm, facGit, facFiles, facHcl, facDot, facMath, facDitaa;
    // Easter eggs inside feature.factory.misc, one axis each (effective only
    // when misc is ON). dedication and sudoku carry GPL-only upstream code.
    static boolean eggApple2, eggCharlie, eggDedication, eggEgg, eggPath, eggRip, eggSudoku;
    static boolean embedOpeniconic, embedStdlib, embedI18n, embedEmoji, embedImages, layoutSmetana;
    static boolean fmtSvg, fmtPng, fmtAtxt, fmtUtxt, fmtEps, fmtLatex, fmtVdx, fmtHtml5,
        fmtBraille, fmtPdf, fmtXmi, fmtScxml, fmtGraphml;

    static final LinkedHashSet<String> FACTORY_KEEP = new LinkedHashSet<>();
    // ASM surgeons: collected as SPECS (order preserved) then run in ONE
    // JVM (PatchBatchRunner); one launch per patcher used to cost ~0.7-1 s each.
    static final List<String[]> PATCH_SPECS = new ArrayList<>();

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length < 2) { System.err.println("usage: StripPlantumlDriver <pristine.jar> <out.jar> [flags…]"); System.exit(2); }
        String pristine = args[0];
        OUT = args[1];

        // $3..: each flag with its default (true for sequence/svg, false otherwise).
        facSequence      = flag(args, 3, true);
        facActivity      = flag(args, 4, false);
        facState         = flag(args, 5, false);
        fmtSvg           = flag(args, 6, true);
        fmtPng           = flag(args, 7, false);
        facMindmap       = flag(args, 8, false);
        facWbs           = flag(args, 9, false);
        facTiming        = flag(args, 10, false);
        facNwdiag        = flag(args, 11, false);
        facSalt          = flag(args, 12, false);
        facEbnf          = flag(args, 13, false);
        facRegex         = flag(args, 14, false);
        facClass         = flag(args, 15, false);
        facObject        = flag(args, 16, false);
        facComponent     = flag(args, 17, false);
        facDeployment    = flag(args, 18, false);
        facUsecase       = flag(args, 19, false);
        facEr            = flag(args, 20, false);
        facJson          = flag(args, 21, false);
        facYaml          = flag(args, 22, false);
        facChart         = flag(args, 23, false);
        facActivityLegacy= flag(args, 24, false);
        facArchimate     = flag(args, 25, false);
        facGantt         = flag(args, 26, false);
        embedOpeniconic  = flag(args, 27, false);
        embedStdlib      = listOn(args, 28);
        embedI18n        = flag(args, 29, false);
        embedEmoji       = flag(args, 30, false);
        embedImages      = flag(args, 31, false);
        layoutSmetana    = flag(args, 32, false);
        fmtAtxt          = flag(args, 33, false);
        fmtUtxt          = flag(args, 34, false);
        fmtEps           = flag(args, 35, false);
        fmtLatex         = flag(args, 36, false);
        fmtVdx           = flag(args, 37, false);
        fmtHtml5         = flag(args, 38, false);
        fmtBraille       = flag(args, 39, false);
        fmtPdf           = flag(args, 40, false);
        fmtXmi           = flag(args, 41, false);
        fmtScxml         = flag(args, 42, false);
        fmtGraphml       = flag(args, 43, false);
        facMisc          = flag(args, 44, false);
        facBoard         = flag(args, 45, false);
        facBpm           = flag(args, 46, false);
        facGit           = flag(args, 47, false);
        facFiles         = flag(args, 48, false);
        facHcl           = flag(args, 49, false);
        facDot           = flag(args, 50, false);
        facMath          = flag(args, 51, false);
        facDitaa         = flag(args, 52, false);
        eggApple2        = facMisc && flag(args, 53, false);
        eggCharlie       = facMisc && flag(args, 54, false);
        eggDedication    = facMisc && flag(args, 55, false);
        eggEgg           = facMisc && flag(args, 56, false);
        eggPath          = facMisc && flag(args, 57, false);
        eggRip           = facMisc && flag(args, 58, false);
        eggSudoku        = facMisc && flag(args, 59, false);

        // Pass stamp: hash(args + pristine + driver/patcher sources). If it
        // matches the previous run and the patched jar exists, the whole pass
        // (~28 s: zip + the ASM surgeons) is skipped; the jar is a pure
        // product of those inputs. Any flag, patcher or pristine change
        // invalidates the hash (exhaustive: no silent staleness).
        String stamp = passStamp(args, pristine);
        Path stampFile = Path.of(OUT).resolveSibling(".strip.stamp");
        if (Files.exists(Path.of(OUT)) && Files.exists(stampFile)
                && stamp.equals(Files.readString(stampFile).trim())) {
            System.out.println("strip_plantuml_jsonly: up to date (stamp), pass skipped → " + OUT);
            return;
        }

        // --- FACTORY_KEEP: feature.factory.* flag → *DiagramFactory to KEEP ---
        if (facSequence)      addKeep("net/sourceforge/plantuml/sequencediagram/SequenceDiagramFactory");
        if (facActivity)      addKeep("net/sourceforge/plantuml/activitydiagram3/ActivityDiagramFactory3");
        if (facState)         addKeep("net/sourceforge/plantuml/statediagram/StateDiagramFactory");
        if (facMindmap)       addKeep("net/sourceforge/plantuml/mindmap/MindMapDiagramFactory");
        if (facWbs)           addKeep("net/sourceforge/plantuml/wbs/WBSDiagramFactory");
        if (facTiming)        addKeep("net/sourceforge/plantuml/timingdiagram/TimingDiagramFactory");
        if (facNwdiag)        addKeep("net/sourceforge/plantuml/nwdiag/NwDiagramFactory");
        if (facSalt)          addKeep("net/sourceforge/plantuml/salt/PSystemSaltFactory");
        if (facEbnf)          addKeep("net/sourceforge/plantuml/ebnf/PSystemEbnfFactory");
        if (facRegex)         addKeep("net/sourceforge/plantuml/regexdiagram/PSystemRegexFactory");
        if (facClass || facObject)
            addKeep("net/sourceforge/plantuml/classdiagram/ClassDiagramFactory");
        if (facComponent || facDeployment || facUsecase || facArchimate)
            addKeep("net/sourceforge/plantuml/descdiagram/DescriptionDiagramFactory");
        if (facEr)            addKeep("net/sourceforge/plantuml/cheneer/ChenEerDiagramFactory");
        if (facJson)          addKeep("net/sourceforge/plantuml/jsondiagram/JsonDiagramFactory");
        if (facYaml)          addKeep("net/sourceforge/plantuml/yaml/YamlDiagramFactory");
        if (facChart)         addKeep("net/sourceforge/plantuml/chart/ChartDiagramFactory");
        if (facActivityLegacy)addKeep("net/sourceforge/plantuml/activitydiagram/ActivityDiagramFactory");
        if (facGantt)         addKeep("net/sourceforge/plantuml/gantt/GanttDiagramFactory");  // 1.2026.6 : project/ → gantt/
        if (embedOpeniconic) {
            addKeep("net/sourceforge/plantuml/openiconic/PSystemListOpenIconicFactory");
            addKeep("net/sourceforge/plantuml/openiconic/PSystemOpenIconicFactory");
        }
        if (embedStdlib)      addKeep("net/sourceforge/plantuml/klimt/sprite/PSystemListArchimateSpritesFactory");
        // factories-100 work: minor types with a dedicated axis, proven
        // byte-identical (factory-* cases in ApiByteCases).
        if (facBoard)         addKeep("net/sourceforge/plantuml/board/BoardDiagramFactory");
        if (facBpm)           addKeep("net/sourceforge/plantuml/bpm/BpmDiagramFactory");
        if (facGit)           addKeep("net/sourceforge/plantuml/gitlog/GitDiagramFactory");
        if (facFiles)         addKeep("net/sourceforge/plantuml/filesdiagram/FilesDiagramFactory");
        if (facHcl)           addKeep("net/sourceforge/plantuml/hcl/HclDiagramFactory");
        if (facDot)           addKeep("net/sourceforge/plantuml/directdot/PSystemDotFactory");
        if (facMath) {
            addKeep("net/sourceforge/plantuml/math/PSystemMathFactory");
            addKeep("net/sourceforge/plantuml/math/PSystemLatexFactory");
        }
        // --- feature.factory.misc: upstream UTILITY/"eggs" factories that
        // render real content AND are PORTABLE to WASM. We keep ONLY the
        // subset that LINKS under TeaVM: colors (named-color table),
        // emoji-list (emoji preview) and creole (standalone @startcreole),
        // exercised by the creole/skinparam corpus.
        //
        // apple2: PORTABLE since 2026-08-20. The blocker (VP8Decoder/
        // ImageInputStream when decoding version/apple2.png WebP) is lifted by
        // the version-images pattern: the image is PRE-DECODED AT BUILD time by
        // the jar's own decoder (VersionImagesGenerator.decodeApple2ViaJar) and the
        // PSystemVersion shadow's getApple2Image serves the embed (getImage);
        // getImageWebp is no longer called hence no longer linked.
        //
        // dedication: PORTABLE since 2026-08-20 (the blocker list
        // Executors/Preferences/SHA512/setRGB dated from an earlier version;
        // in 1.2026.6 what remains is getResourceAsStream -> verbatim
        // DedicationData embed, and runtime WebP decoding -> SFile direct-path
        // overlay + 5-method ImageInputStream shim; BlumBlumShub/MTRandom/
        // BigInteger crypto = pure linkable Java). Pending: directdot (paired
        // with graphviz), ditaa/jcckit (external engines, separate work).
        if (facDitaa) {
            // ditaa: third-party ASCII-art engine (org.stathissideris.ascii2image,
            // classes INSIDE the jar like jcckit), Graphics2D rendering -> our
            // RasterGraphics2D. Dedicated axis (big engine).
            addKeep("net/sourceforge/plantuml/ditaa/PSystemDitaaFactory");
        }
        if (facMisc) {
            addKeep("net/sourceforge/plantuml/eggs/PSystemColorsFactory");
            addKeep("net/sourceforge/plantuml/emoji/PSystemListEmojiFactory");
            addKeep("net/sourceforge/plantuml/klimt/creole/legacy/PSystemCreoleFactory");
            // factories-100 work: INFO diagrams and portable eggs
            // (they link under TeaVM, proven by the build; parity pinned by
            // the factory-* cases whenever a triggering source is known).
            // donors depends on the CompressionBrotli shadow (brotli C module);
            // charlie/stdlib-listing depend on the version-images / stdlib
            // embeds (full build) and render the CLI-aligned error otherwise.
            if (eggSudoku) addKeep("net/sourceforge/plantuml/sudoku/PSystemSudokuFactory");
            addKeep("net/sourceforge/plantuml/donors/PSystemDonorsFactory");
            addKeep("net/sourceforge/plantuml/donors/PSystemSkinparameterListFactory");
            addKeep("net/sourceforge/plantuml/klimt/sprite/StdlibDiagramFactory");
            addKeep("net/sourceforge/plantuml/klimt/sprite/ListSpriteDiagramFactory");
            addKeep("net/sourceforge/plantuml/eggs/PSystemWelcomeFactory");
            if (eggCharlie) addKeep("net/sourceforge/plantuml/eggs/PSystemCharlieFactory");
            if (eggEgg) addKeep("net/sourceforge/plantuml/eggs/PSystemEggFactory");
            if (eggApple2) addKeep("net/sourceforge/plantuml/eggs/PSystemAppleTwoFactory");
            if (eggDedication) addKeep("net/sourceforge/plantuml/dedication/PSystemDedicationFactory");
            if (eggPath) addKeep("net/sourceforge/plantuml/eggs/PSystemPathFactory");
            if (eggRip) addKeep("net/sourceforge/plantuml/eggs/PSystemRIPFactory");
            addKeep("net/sourceforge/plantuml/definition/PSystemDefinitionFactory");
            addKeep("net/sourceforge/plantuml/version/PSystemLicenseFactory");
            addKeep("net/sourceforge/plantuml/crash/CrashDiagramFactory");
            addKeep("net/sourceforge/plantuml/flowdiagram/FlowDiagramFactory");
            addKeep("net/sourceforge/plantuml/packetdiag/PacketDiagramFactory");
            // wire (@startwire, experimental upstream): pure UGraphic, no
            // graphviz needed; without this keep the directive fell into
            // "Diagram not supported" where the CLI renders the diagram
            // (covered by tests/corpus/coverage-sweep).
            addKeep("net/sourceforge/plantuml/wire/WireDiagramFactory");
            // `help themes|colors|fonts|keywords|types`: textual help
            // diagram; the theme list comes from ThemeUtils (shadow, embedded
            // list on the embed.themes axis). Parity pinned by the
            // help-themes case in ApiByteCases.
            addKeep("net/sourceforge/plantuml/help/HelpFactory");
            // env-info family (tests/corpus/env-info, outside the byte scope):
            // INFORMATION diagrams rendered for visual inspection.
            //   version   → runtime info (wasm side: THIS runtime's);
            //   listfonts → GraphicsEnvironment.getAvailableFontFamilyNames(),
            //               now implemented by our shim (families actually
            //               embedded, feature.fonts.* axes).
            // `license` was TRIED then dropped: PSystemLicense → LicenseInfo
            // pulls java.util.prefs.Preferences + SignatureUtils.getSHA512raw
            // (license-key machinery), disproportionate shims.
            addKeep("net/sourceforge/plantuml/version/PSystemVersionFactory");
            addKeep("net/sourceforge/plantuml/font/PSystemListFontsFactory");
        }

        if (!Files.isRegularFile(Path.of(pristine))) {
            System.err.println("strip_plantuml_jsonly: pristine jar not found: " + pristine); System.exit(1);
        }
        Files.createDirectories(Path.of(OUT).toAbsolutePath().getParent());
        Files.copy(Path.of(pristine), Path.of(OUT), StandardCopyOption.REPLACE_EXISTING);

        // --- 1. strip the JS-only classes (always) ---
        zipDel(
            "net/sourceforge/plantuml/teavm/browser/*",
            "net/sourceforge/plantuml/teavm/SvgGraphicsTeaVM*",
            "net/sourceforge/plantuml/teavm/GraphVizjsTeaVMEngine*",
            "net/sourceforge/plantuml/teavm/StringBounderTeaVM*",
            "net/sourceforge/plantuml/emoji/Emoji*",
            "net/sourceforge/plantuml/utils/SignatureUtils*",
            "net/sourceforge/plantuml/klimt/awt/PortableImageTeaVM*",
            "net/sourceforge/plantuml/png/PngIO.class",
            "net/sourceforge/plantuml/klimt/font/UFontContext*",
            "net/sourceforge/plantuml/klimt/font/UnusedSpace*",
            // API themes/includes axis (render-puml args, ALWAYS wired):
            // our ThemeUtils / EaterInclude / PathSystem shadows serve the
            // host-provided bytes (UserResources.THEMES/INCLUDES). PathSystem's
            // stdlib route stays gated on BuildConfig.EMBED_STDLIB
            // in the shadow (tree-shaking purity). See MANIFEST api-*-shadow.
            "net/sourceforge/plantuml/theme/ThemeUtils.class",
            "net/sourceforge/plantuml/tim/EaterInclude.class",
            "net/sourceforge/plantuml/nio/PathSystem.class",
            // dedication overlays (see MANIFEST dedication-embed-shadow,
            // sfile-webp-direct, argon2-singlethread): WebP payload embeds +
            // VP8Decoder direct path + sequential Argon2. Strip so the
            // overlays win at link.
            "net/sourceforge/plantuml/dedication/Dedications.class",
            "net/sourceforge/plantuml/security/SFile.class",
            "net/sourceforge/plantuml/argon2/algorithm/FillMemory.class",
            // ditaa overlays (see MANIFEST portableimage-build-teavm,
            // ditaa-imagehandler-notracker): build(BufferedImage) wraps the
            // int[] shim in a PortableImageTeaVM; dead MediaTracker field
            // removed. Strip so the overlays win at link.
            "net/sourceforge/plantuml/klimt/awt/PortableImageFactory.class",
            "org/stathissideris/ascii2image/graphics/ImageHandler.class",
            // math inline overlays (see MANIFEST math-inline-jlatexmath):
            // Class.forName reflection -> DIRECT calls into vendored jlatexmath
            // (TeaVM requires static reachability); ConverterSvg reproduces
            // the CLI's batik-absent failure. Strip so the overlays win.
            "net/sourceforge/plantuml/math/TeXIconBuilder.class",
            "net/sourceforge/plantuml/math/ConverterSvg.class",
            // jlatexmath overlays (origin patches/upstream/jlatexmath-1.0.7,
            // see MANIFEST jlatexmath-noreflect): MacroInfo replaces the
            // reflective Method+invoke with the direct NewCommandMacro.
            // executeMacro call; JavaFontRenderingBox reads KERNING/LIGATURES
            // directly (the 1.5-compat getField is not TeaVM-linkable). Strip
            // so the overlays win at link.
            "org/scilab/forge/jlatexmath/MacroInfo.class",
            "org/scilab/forge/jlatexmath/JavaFontRenderingBox.class",
            "org/scilab/forge/jlatexmath/DefaultTeXFontParser.class",
            "org/scilab/forge/jlatexmath/DefaultTeXFontParser$*.class",
            "org/scilab/forge/jlatexmath/TeXFormula.class",
            "org/scilab/forge/jlatexmath/TeXFormula$FontInfos.class",
            "org/scilab/forge/jlatexmath/TeXFormula$TeXIconBuilder.class",
            // PSystemError overlay: our getRootDrawable
            // removes the `!isTeaVM()` guard around the "Welcome" screen (shown by
            // the CLI for any error < 5 lines) and omits the temporal-decorations
            // block (not portable). The jar class MUST be stripped so the overlay
            // wins at link. See MANIFEST pserror-welcome-notesting.
            "net/sourceforge/plantuml/error/PSystemError.class",
            // PSystemWelcome overlay: embeds logo.png
            // (getResourceAsStream is null under WASI). Strip so the overlay wins at
            // link. See MANIFEST pserror-welcome-notesting.
            "net/sourceforge/plantuml/eggs/PSystemWelcome.class",
            // PSystemVersion overlay: wasm-truthful info block
            // (license/GraphViz/runtime/locale + logo) instead of the isTeaVM
            // skip. Strip so the overlay wins at link.
            // See MANIFEST psystemversion-wasm-env.
            "net/sourceforge/plantuml/version/PSystemVersion.class",
            // PSystemBuilder2 STUB overlay: the upstream JS port's 2nd
            // factory catalog bypassed the feature.factory.* axis (linked via
            // dead isTeaVM branches of BlockUml/EmbeddedDiagram; TeaVM scans
            // dead code). Strip so the stub wins at link.
            // See MANIFEST psystembuilder2-stub.
            "net/sourceforge/plantuml/teavm/PSystemBuilder2.class",
            // crash-flashcode-wasm overlays: source QR + truthful env info
            // on the crash panel (visual parity with the CLI). Strip so the
            // overlays win at link. See MANIFEST crash-flashcode-wasm.
            "net/sourceforge/plantuml/flashcode/FlashCodeFactory.class",
            "net/sourceforge/plantuml/flashcode/FlashCodeUtilsZxing.class",
            "net/sourceforge/plantuml/cli/OptionPrint.class");
        System.out.println("strip_plantuml_jsonly: stripped JS-only classes → " + OUT);

        // --- 2. conditional strips (gated per axis) ---
        if (fmtAtxt || fmtUtxt) {
            // 1.2026.6: TextStringBounder overlay REMOVED; upstream dropped the
            // FontRenderContext dependency (implements StringBounder directly,
            // no more super(FileFormat.gg.getFontRenderContext()) that used to NPE).
            // The verbatim jar suffices, nothing left to strip here.
        }
        // UNCONDITIONAL since 1.2026.6: upstream added `native
        // jsGetPathLine` (browser JS hook) to OpenIconic; the pristine class
        // no longer COMPILES under TeaVM even with the axis OFF (seen on the
        // zero-embed-sequence build). The shadow is always compiled and reads
        // OpenIconicData (empty stub when the axis is OFF → icon absent,
        // upstream WASI behavior unchanged).
        System.out.println("strip_plantuml_jsonly: strip OpenIconic + PSystemListOpenIconic (shadows, unconditional)");
        zipDel("net/sourceforge/plantuml/openiconic/OpenIconic.class",
               "net/sourceforge/plantuml/openiconic/PSystemListOpenIconic.class");
        // 1.2026.6: the GanttDiagramFactory/RegexComposed/SentenceAnd* shadows
        // are REMOVED (gantt language layer rewritten upstream, no more O(N³)
        // expansion). BUT the RegexLeaf shadow is KEPT and becomes UNCONDITIONAL:
        // its fast path (precompiled patterns + FOX_CACHE) avoids the deep
        // recursion of the TeaVM regex engine (one frame per character inside a
        // quantified group) → without it, ~42 long-line entries trap with
        // "call stack exhausted" (128 KB wasmi stack).
        System.out.println("strip_plantuml_jsonly: strip RegexLeaf (anti-recursion fast-path shadow)");
        zipDel("net/sourceforge/plantuml/regex/RegexLeaf.class");
        // 1.2026.6: TextBlockVertical shadow (flattens the mergeTB chain, else
        // recursion linear in the number of lines → 128 KB wasmi stack trap on
        // the home-grown-layout families; see overlay textblockvertical-flatten).
        System.out.println("strip_plantuml_jsonly: strip TextBlockVertical (anti-recursion flatten shadow)");
        zipDel("net/sourceforge/plantuml/klimt/shape/TextBlockVertical.class");
        // 1.2026.6: DiagramSourceCompressor shadow (removes the reluctant
        // DOTALL regex of compressOld/clean1: TeaVM recursion of 2 frames per
        // character on any non-@startuml source → wasmi trap; see overlay
        // diagramsourcecompressor-noregex, successor of ArobaseStringCompressor).
        System.out.println("strip_plantuml_jsonly: strip DiagramSourceCompressor (shadow without the DOTALL regex)");
        zipDel("net/sourceforge/plantuml/code/DiagramSourceCompressor.class");
        // CompressionBrotli shadow (decompress -> BrotliBridge, C module):
        // the pure-Java org.brotli decoder fails under TeaVM (see MANIFEST
        // brotli-bridge-transcoder). Unconditional strip, the shadow always
        // compiles.
        System.out.println("strip_plantuml_jsonly: strip CompressionBrotli (shadow BrotliBridge)");
        zipDel("net/sourceforge/plantuml/code/CompressionBrotli.class");
        // PSystemVersionFactory shadow: the `stdlib` match leaves the TeaVM
        // guard (listing served by the StdlibData embed); key*/testdot stay
        // guarded (license/Preferences + dot probe not linkable).
        System.out.println("strip_plantuml_jsonly: strip PSystemVersionFactory (shadow stdlib-listing)");
        zipDel("net/sourceforge/plantuml/version/PSystemVersionFactory.class");
        // GraphvizRuntimeEnvironment shadow: isTeaVM branch at the head of
        // the process-Graphviz creators -> embedded engine (GraphvizTeaVM),
        // vizjs/ProcessBuilder folded dead. See MANIFEST direct-dot.
        System.out.println("strip_plantuml_jsonly: strip GraphvizRuntimeEnvironment (embedded-engine shadow)");
        zipDel("net/sourceforge/plantuml/dot/GraphvizRuntimeEnvironment.class");
        // LicenseInfo shadow: prefs/signature removed (java.util.prefs and
        // SHA-512 not linkable); retrieveQuick degenerates to NONE = CLI with
        // no license installed. See MANIFEST license-wasi.
        System.out.println("strip_plantuml_jsonly: strip LicenseInfo (shadow without prefs/signature)");
        zipDel("net/sourceforge/plantuml/version/LicenseInfo.class");
        // WindowsDotArchive shadow: isThereArchive=true (graphviz.dat IS
        // in the pinned jar; getResourceAsStream null under WASI lied to the
        // license text). See MANIFEST license-wasi.
        System.out.println("strip_plantuml_jsonly: strip WindowsDotArchive (shadow isThereArchive)");
        zipDel("net/sourceforge/plantuml/windowsdot/WindowsDotArchive.class");
        if (embedStdlib) {
            System.out.println("strip_plantuml_jsonly: embed.stdlib → strip SpriteImage + SpmChannel + PSystemListArchimateSprites (shadows)");
            // NB: PathSystem.class is now stripped UNCONDITIONALLY
            // (JS-only block above, api-includes axis), no longer here.
            zipDel("net/sourceforge/plantuml/klimt/sprite/SpriteImage.class",
                   "net/sourceforge/plantuml/klimt/sprite/SpriteImage$*.class",
                   "net/sourceforge/plantuml/preproc/spm/SpmChannel.class",
                   "net/sourceforge/plantuml/klimt/sprite/PSystemListArchimateSprites.class");
        }
        if (embedStdlib || embedEmoji) {
            System.out.println("strip_plantuml_jsonly: embed.stdlib|emoji → strip SvgNanoParser (shadow re2j)");
            // 1.2026.6: SvgNanoParser moved emoji/ → svg/parser/.
            zipDel("net/sourceforge/plantuml/svg/parser/SvgNanoParser.class",
                   "net/sourceforge/plantuml/svg/parser/SvgNanoParser$*.class");
        }
        if (embedI18n) {
            System.out.println("strip_plantuml_jsonly: embed.i18n → strip I18n (shadow, removes the isTeaVM short-circuit)");
            zipDel("net/sourceforge/plantuml/utils/I18n.class");
        }
        if (embedImages) {
            System.out.println("strip_plantuml_jsonly: embed.images → strip AtomImg (overlay)");
            zipDel("net/sourceforge/plantuml/klimt/creole/atom/AtomImg.class");
        }
        // SImageIO: UNCONDITIONAL since the banners work (the pristine class
        // under TeaVM builds PortableImageTeaVM with empty pixels then
        // getBufferedImage AIOOBEs on the image banners of the minimal
        // variants: welcome/logo, error panels). The shadow writes the
        // EmbeddedDataUrlImage verbatim and encodes the rest via writePngJdk;
        // the C bridges (zlib/libjpeg) are merged by the postprocess according
        // to the imports actually reachable.
        System.out.println("strip_plantuml_jsonly: strip SImageIO (shadow, unconditional)");
        zipDel("net/sourceforge/plantuml/security/SImageIO.class");

        // --- 3. ASM pass: compile (with cache) then run the surgeons ---
        asmCp = resolveAsm();
        if (asmCp == null) {
            System.err.println("strip_plantuml_jsonly: ASM 9.8 not found under " + System.getProperty("user.home")
                + "/.m2/repository - cannot patch TeaVM guards");
            System.exit(1);
        }
        for (String p : new String[]{"PatchTeaVmGuards", "PatchFactoryList", "PatchNoopMethods",
                "PatchFormatKeep", "PatchSvekOnly", "PatchClockCalls", "PatchRandomCalls",
                "PatchSmetanaLock", "PatchEpsFormat", "PatchVdxDumpStack", "PatchXmiCustomStub",
                "PatchPngStubs", "PatchBrailleStringBounder", "PatchBatchRunner", "PatchCliWasm",
                "PatchEnvCalls", "PatchResourceBuiltins", "PatchFlowOrder", "PatchTikzStringBounder",
                "PatchPdfStubs", "PatchPdfAfm", "PatchPdfStringBounder", "PatchPdfPixelDriver",
                "PatchPdfDeterminism", "PatchWebpSystemExit", "PatchJlmResources"}) {
            Path cls = Path.of(HERE, p + ".class"), src = Path.of(HERE, p + ".java");
            if (!Files.exists(cls) || Files.getLastModifiedTime(src).compareTo(Files.getLastModifiedTime(cls)) > 0)
                exec(List.of("javac", "-cp", asmCp, "-d", HERE, src.toString()));
        }

        // svek gate: state OR class/object/component/deployment/usecase/er/archimate
        boolean svek = facState || facClass || facObject || facComponent || facDeployment
            || facUsecase || facEr || facArchimate;

        // PatchTeaVmGuards: -Dsvek, -Dlayout.smetana (if svek), -Dseqtxt
        // (atxt|utxt), -Dformat.eps (gate of the UFontImpl.getFamily flip)
        List<String> guardProp = new ArrayList<>();
        if (svek) guardProp.add("-Dsvek=true");
        if (layoutSmetana && svek) guardProp.add("-Dlayout.smetana=true");
        boolean seqtxt = fmtAtxt || fmtUtxt;
        if (seqtxt) guardProp.add("-Dseqtxt=true");
        if (fmtEps) guardProp.add("-Dformat.eps=true");
        if (embedStdlib) guardProp.add("-Dembed.stdlib=true");
        runPatch(guardProp, "PatchTeaVmGuards");
        if (eggDedication) {
            // dedication: System.exit(I) in the webp decoder's error branches
            // (MacroBlock) -> POP (System.exit absent from the classlib).
            System.out.println("strip_plantuml_jsonly: dedication → PatchWebpSystemExit (System.exit → POP in webp/MacroBlock)");
            runPatch(List.of(), "PatchWebpSystemExit");
        }
        if (facMath) {
            System.out.println("strip_plantuml_jsonly: facMath → PatchJlmResources (getResourceAsStream org/scilab → embed JlmData)");
            runPatch(List.of(), "PatchJlmResources");
        }

        // Clock pin: ALWAYS (no-op while ClockSource is unconfigured)
        System.out.println("strip_plantuml_jsonly: PatchClockCalls (wall-clock → ClockSource)");
        addSpec(List.of(), "PatchClockCalls", "--in-place", OUT, OUT);

        // CLI argv machinery: ALWAYS. Makes CliParsed/CliOptions linkable so
        // WasmEntry can route host argv through the upstream parser (ctor made
        // public, non-portable action refs stubbed). Cf. MANIFEST (cli-args-wasm).
        System.out.println("strip_plantuml_jsonly: PatchCliWasm (CliOptions ctor public, CliFlag actions stubbed)");
        runPatch(List.of(), "PatchCliWasm");

        // Env pin: ALWAYS. Every System.getenv call site of the jar reads the
        // host-provided `env:` dict (EnvSource) instead of the empty WASI env.
        // No --overlay counterpart: the reference CLI reads the REAL process
        // environment (set by the test harness). Cf. MANIFEST (env-pin).
        System.out.println("strip_plantuml_jsonly: PatchEnvCalls (System.getenv → EnvSource)");
        addSpec(List.of(), "PatchEnvCalls", "--in-place", OUT, OUT);

        // Outside-world builtins: ALWAYS. %load_json / %file_exists resolve in
        // the resources: dict instead of the dead WASI filesystem (they were
        // SILENT divergences: default JSON / false while the CLI reads files).
        // Cf. MANIFEST (resource-builtins).
        System.out.println("strip_plantuml_jsonly: PatchResourceBuiltins (%load_json + %file_exists → resources)");
        runPatch(List.of(), "PatchResourceBuiltins");

        // Seed pin: ALWAYS. Every seedless `new Random()` in the jar
        // (%random, PSystemError pixel, SudokuDLX) → SeedSource.next()
        // (deterministic rotation, configurable via render-puml's random-seeds
        // arg). GenRefs.java applies the SAME rewrite to the CLI (--overlay) →
        // byte-identical contract on both sides. See MANIFEST (random-pin).
        System.out.println("strip_plantuml_jsonly: PatchRandomCalls (new Random() → SeedSource)");
        addSpec(List.of(), "PatchRandomCalls", "--in-place", OUT, OUT);

        // Flow order pin: ALWAYS. FlowDiagram/golem index tiles by identity-hash
        // Map<Tile,...> whose iteration order was per-run random on BOTH sides;
        // HashMap -> LinkedHashMap (insertion order) makes @startflow byte-stable.
        // GenRefs.java applies the SAME rewrite to the CLI (--overlay). Cf.
        // MANIFEST (flow-order-pin).
        System.out.println("strip_plantuml_jsonly: PatchFlowOrder (FlowDiagram/golem HashMap → LinkedHashMap)");
        addSpec(List.of(), "PatchFlowOrder", "--in-place", OUT, OUT);

        if (svek) {
            // 1.2026.6: ClusterDotString overlay REMOVED; upstream now codes
            // `TeaVM.isTeaVM() ? true : ...` itself on the protection ternary
            // (our fix adopted upstream), the verbatim jar suffices.
            // 2026-08-13: PatchCluster REMOVED. It worked around the same TeaVM
            // EH shadow-stack codegen bug as getFont/Smetana ("popping from
            // empty stack" in meth_nsps_Cluster_drawU, handler-id dispatch on a
            // bodyBlock-INT32-expression). Fixed at the source by Fix B of the
            // teavm patch; build without PatchCluster validated, make test 1172/1173 byte-id.

            List<String> smetProp = new ArrayList<>();
            if (layoutSmetana) {
                smetProp.add("-Dlayout.smetana=true");
                System.out.println("strip_plantuml_jsonly: svek factory active → PatchSvekOnly (layout.smetana ON: isUseElk → false, ELK branch removed, Smetana kept)");
            } else {
                System.out.println("strip_plantuml_jsonly: svek factory active → PatchSvekOnly (isUseElk/isUseSmetana → false)");
            }
            if (fmtXmi)     smetProp.add("-Dformat.xmi=true");
            if (fmtScxml)   smetProp.add("-Dformat.scxml=true");
            if (fmtGraphml) smetProp.add("-Dformat.graphml=true");
            if (seqtxt)     smetProp.add("-Dseqtxt=true");
            runPatch(smetProp, "PatchSvekOnly");

            if (layoutSmetana) {
                System.out.println("strip_plantuml_jsonly: layout.smetana ON → PatchSmetanaLock (neutralizes CucaDiagramFileMakerSmetana's ReentrantLock)");
                runPatch(List.of(), "PatchSmetanaLock");
            }
        }

        // PatchFactoryList: shrinks the list to the scope (-Dfactory.keep)
        List<String> keepArg = new ArrayList<>();
        if (!FACTORY_KEEP.isEmpty()) keepArg.add("-Dfactory.keep=" + String.join(",", FACTORY_KEEP));
        runPatch(keepArg, "PatchFactoryList");

        runPatch(List.of(), "PatchNoopMethods");

        // PatchFormatKeep: -Dformats (svg guaranteed at minimum)
        LinkedHashSet<String> formats = new LinkedHashSet<>();
        if (fmtSvg)     formats.add("svg");
        if (fmtPng)     formats.add("png");
        if (fmtAtxt)    formats.add("atxt");
        if (fmtUtxt)    formats.add("utxt");
        if (fmtEps)     formats.add("eps");
        if (fmtLatex)   formats.add("latex");
        if (fmtVdx)     formats.add("vdx");
        if (fmtHtml5)   formats.add("html5");
        if (fmtBraille) formats.add("braille");
        if (fmtPdf)     formats.add("pdf");
        if (formats.isEmpty()) formats.add("svg");
        String formatsList = String.join(",", formats);
        System.out.println("strip_plantuml_jsonly: PatchFormatKeep (formats=" + formatsList + ")");
        runPatch(List.of("-Dformats=" + formatsList), "PatchFormatKeep");

        if (fmtEps || fmtLatex) {
            System.out.println("strip_plantuml_jsonly: PatchEpsFormat (leading-zero fix for EPS/Tikz colors)");
            runPatch(List.of(), "PatchEpsFormat");
        }
        if (fmtPdf) {
            // OpenPDF (org.openpdf.*, bundled) drags in dead paths that reference
            // unsupported JDK APIs (mmap fonts, complex-script/FOP shaping, native
            // load); no-op those dead methods so the wasm links (pdf-deadpath-stubs).
            System.out.println("strip_plantuml_jsonly: PatchPdfStubs (no-op dead OpenPDF paths)");
            runPatch(List.of(), "PatchPdfStubs");
            // BaseFont.getResourceStream returns null under WASI; route the
            // standard-14 AFM to the embedded AfmData (pdf-afm-resources).
            System.out.println("strip_plantuml_jsonly: PatchPdfAfm (embedded AFM font metrics)");
            runPatch(List.of(), "PatchPdfAfm");
            // getDefaultStringBounder short-circuits to StringBounderTeaVM under
            // isTeaVM for ALL formats; route PDF to StringBounderOpenPdf (Type1/AFM
            // widths, what the CLI uses) so MediaBox/positions match (pdf-stringbounder).
            System.out.println("strip_plantuml_jsonly: PatchPdfStringBounder (PDF -> StringBounderOpenPdf)");
            runPatch(List.of(), "PatchPdfStringBounder");
            // UGraphicPdf registers no UPixel driver -> pixel-art (salt <<>>) crashes;
            // register our DriverPixelPdf so PDF renders it (pdf-pixel-driver).
            System.out.println("strip_plantuml_jsonly: PatchPdfPixelDriver (register UPixel -> DriverPixelPdf)");
            runPatch(List.of(), "PatchPdfPixelDriver");
            // Pin the 3 non-deterministic PDF fields (Producer version,
            // /CreationDate, /ID) to fixed values; the CLI reference gets the
            // SAME pin via GenRefs overlay (pdf-determinism-pin).
            System.out.println("strip_plantuml_jsonly: PatchPdfDeterminism (pin version/date/id)");
            runPatch(List.of(), "PatchPdfDeterminism");
        }
        if (fmtLatex) {
            // FileFormat.getDefaultStringBounder short-circuits to
            // StringBounderTeaVM under isTeaVM() for ALL formats; route the
            // LaTeX/TikZ formats to StringBounderTikz instead (cf. braille).
            System.out.println("strip_plantuml_jsonly: PatchTikzStringBounder (LATEX -> StringBounderTikz)");
            runPatch(List.of(), "PatchTikzStringBounder");
            // Overlay StringBounderTikz (patches/upstream, tikz-measure-shadow)
            // reroutes text measurement to TikzMetrics/HbBridge; strip the jar
            // class so the overlay wins at link and LatexManager (ProcessBuilder)
            // never enters the reachable graph.
            System.out.println("strip_plantuml_jsonly: strip StringBounderTikz (tikz-measure-shadow overlay wins)");
            zipDel("net/sourceforge/plantuml/StringBounderTikz.class");
        }
        if (fmtVdx) {
            System.out.println("strip_plantuml_jsonly: PatchVdxDumpStack (remove Thread.dumpStack from DriverTextVdx)");
            runPatch(List.of(), "PatchVdxDumpStack");
        }
        if (fmtPng) {
            System.out.println("strip_plantuml_jsonly: PatchPngStubs (no-op DriverRectangleG2d.managePattern)");
            runPatch(List.of(), "PatchPngStubs");
        }
        if (fmtBraille) {
            System.out.println("strip_plantuml_jsonly: PatchBrailleStringBounder (route BRAILLE_PNG bounder, null FRC)");
            runPatch(List.of(), "PatchBrailleStringBounder");
        }
        if (fmtXmi) {
            System.out.println("strip_plantuml_jsonly: PatchXmiCustomStub (stub XmiCucaDiagramCustom ServiceLoader/reflection)");
            runPatch(List.of(), "PatchXmiCustomStub");
        }

        flushPatches();
        Files.writeString(stampFile, stamp);
        System.out.println("strip_plantuml_jsonly: wrote " + OUT);
    }

    /** Exhaustive hash of the pass INPUTS: args, pristine jar bytes,
     *  driver and patches/plantuml/ sources (the patched jar depends on
     *  nothing else). */
    static String passStamp(String[] args, String pristine) throws IOException {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(String.join("\u0000", args).getBytes());
            md.update(Files.readAllBytes(Path.of(pristine)));
            md.update(Files.readAllBytes(Path.of("build-tools/StripPlantumlDriver.java")));
            List<Path> srcs = new ArrayList<>();
            try (var s = Files.newDirectoryStream(Path.of(HERE), "*.java")) { s.forEach(srcs::add); }
            srcs.sort(java.util.Comparator.comparing(Path::toString));
            for (Path ps : srcs) md.update(Files.readAllBytes(ps));
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- helpers ----

    static boolean flag(String[] args, int bashIdx, boolean def) {
        int i = bashIdx - 1;                    // $1 → args[0]
        if (i >= args.length) return def;
        return "true".equals(args[i]);
    }

    /** A list-valued axis (feature.embed.stdlib: none, all or names) is on
     *  unless it is none or empty. */
    static boolean listOn(String[] args, int bashIdx) {
        int i = bashIdx - 1;
        if (i >= args.length) return false;
        String v = args[i].strip();
        return !v.isEmpty() && !v.equalsIgnoreCase("none");
    }

    static void addKeep(String cls) { FACTORY_KEEP.add(cls); }  // LinkedHashSet dedup

    /** `zip -dq OUT patterns… || true`: zip returns 12 when a pattern matched nothing → tolerated. */
    static void zipDel(String... patterns) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of("zip", "-dq", OUT));
        cmd.addAll(List.of(patterns));
        new ProcessBuilder(cmd).inheritIO().start().waitFor();   // exit code ignored (|| true)
    }

    static List<String> javaCmd(List<String> props, String patch, String... patchArgs) {
        List<String> cmd = new ArrayList<>();
        cmd.add("java");
        cmd.addAll(props);
        cmd.add("-cp"); cmd.add(HERE + File.pathSeparator + asmCp);
        cmd.add(patch);
        cmd.addAll(List.of(patchArgs));
        return cmd;
    }

    /** Collects the spec (deferred execution in one JVM, see flushPatches). */
    static void runPatch(List<String> props, String patch) {
        addSpec(props, patch, OUT, OUT);
    }

    static void addSpec(List<String> props, String patch, String... patchArgs) {
        StringBuilder kv = new StringBuilder();
        for (String d : props) {           // "-Dk=v" → "k=v"
            if (kv.length() > 0) kv.append('\u001F');
            kv.append(d.substring(2));
        }
        PATCH_SPECS.add(new String[]{patch, kv.length() == 0 ? "-" : kv.toString(),
                patchArgs.length == 0 ? "-" : String.join("\u001F", patchArgs)});
    }

    static void flushPatches() throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of("java", "-cp", HERE + File.pathSeparator + asmCp,
                "PatchBatchRunner"));
        for (String[] s : PATCH_SPECS)
            cmd.addAll(List.of("--patch", s[0], "--props", s[1], "--args", s[2]));
        exec(cmd);
        PATCH_SPECS.clear();
    }

    static String resolveAsm() {
        String m2 = System.getProperty("user.home") + "/.m2/repository";
        String[] jars = {
            m2 + "/org/ow2/asm/asm/9.8/asm-9.8.jar",
            m2 + "/org/ow2/asm/asm-tree/9.8/asm-tree-9.8.jar",
            m2 + "/org/ow2/asm/asm-analysis/9.8/asm-analysis-9.8.jar",
        };
        List<String> found = new ArrayList<>();
        for (String j : jars) if (Files.exists(Path.of(j))) found.add(j);
        return found.isEmpty() ? null : String.join(File.pathSeparator, found);
    }

    static void exec(List<String> cmd) throws IOException, InterruptedException {
        int rc = new ProcessBuilder(cmd).inheritIO().start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }
}
