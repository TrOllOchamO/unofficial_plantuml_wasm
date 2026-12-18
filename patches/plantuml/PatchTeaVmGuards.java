// PROVENANCE: technique reused from patches/plantuml/PatchColorGuard.java (isTeaVM()->ICONST_0). Category: GLUE (build, ASM pass).
//
// Neutralizes the `if (TeaVM.isTeaVM()) throw UOE` guards that make the CLI
// exportDiagram path unusable under TeaVM, e.g.:
//   - net.atmp.ImageBuilder.createUGraphic
//   - net.sourceforge.plantuml.BlockUml.getDiagram
//
// net.sourceforge.plantuml.teavm.TeaVM.isTeaVM() carries @PlatformMarker: the
// TeaVM compiler folds it to `true` at codegen, so the guard throws at
// runtime. We surgically rewrite the INVOKESTATIC isTeaVM()Z call into
// ICONST_0 (push false) IN THE TARGETED METHODS ONLY - the non-TeaVM branch
// (SVG -> createUGraphicSVG / PSystemBuilder.createPSystem) is then executed.
// All the other ~90 isTeaVM() guards (WASI-safe paths) stay intact.
//
// Loud failure: if a targeted method does not contain exactly one isTeaVM()
// guard, an IOException is thrown (upstream changed -> review).
//
// The pass ALSO does a call-site swap (method spec suffixed `~embedfmt`):
// in EmbeddedDiagram.drawU, the `StringBounder.getFileFormat()` calls are
// redirected to `EmbedFormat.of(StringBounder)`. Under TeaVM,
// StringBounderTeaVM.getFileFormat() returns FileFormat.SVG hardcoded; an
// embedded sub-diagram ({{salt}}/{{uml}}) in a PNG render was therefore
// encoded as SVG then re-read by the PNG decoder (SImageIO.read -> "Bad PNG
// signature"), leaving the widget empty (salt-032..035). EmbedFormat.of
// returns the REAL current output format.
//
// Usage: java PatchTeaVmGuards <in.jar> <out.jar>   (in may == out)

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class PatchTeaVmGuards {

    private static final String TEAVM = "net/sourceforge/plantuml/teavm/TeaVM";

    // owner-class -> method-name to patch (one isTeaVM() guard expected each).
    private static final Map<String, String> TARGETS = new HashMap<>();
    static {
        // 1.2026.6: net/atmp/ImageBuilder REMOVED upstream (export reworked
        // into UgDiagram/TextBlockExporter, WITHOUT a throwing guard on the
        // export path: the upstream TeaVM port now renders through the real
        // pipeline). The createUGraphic target is therefore removed. NB:
        // TextBlockExporter keeps an `if (!isTeaVM())` around the UGraphicG2d
        // URL collection (PNG cmap): neutralize it IF the PNG measurement
        // shows a gap on links.
        TARGETS.put("net/sourceforge/plantuml/BlockUml.class", "getDiagram");
        // API themes axis (render-puml `themes` arg, ALWAYS wired):
        // TContext.executeTheme starts with `if (isTeaVM()) return;` - ALL of
        // the `!theme X` processing is skipped under TeaVM (theme silently
        // ignored, whereas the CLI loads the theme or raises "Cannot load
        // theme"). Neutralizing rolls out EaterTheme -> our ThemeUtils shadow
        // (host bytes via UserResources.THEMES, bundled/local nulls under
        // WASI) - and ALSO aligns the failure case on the CLI's error banner.
        TARGETS.put("net/sourceforge/plantuml/tim/TContext.class", "executeTheme");
        // 1.2026.6: Stdlib.getJsonResource starts with `if (isTeaVM()) return
        // PathSystem.fetch().getTeaVMStdlibJson(...)` (browser JS hook, null
        // stub here). Neutralized to roll out the upstream NON-TeaVM path
        // (retrieve -> SpmChannel/StdlibData -> Json.parse), byte-exact: the
        // %loadJSON of stdlib includes (archimate/office) works like the CLI.
        TARGETS.put("net/sourceforge/plantuml/preproc/Stdlib.class", "getJsonResource");
        // 1.2026.6: EmbeddedDiagram (nested {{salt}}/{{uml}}): the CLI's
        // !isTeaVM() path renders the sub-diagram as SVG and wraps it in an
        // <image> data-URI; the TeaVM branch (JS port) draws inline ->
        // divergent. Two guards to neutralize (dimension + drawing); our
        // StringBounderTeaVM answers matchesProperty("SVG") like the CLI.
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class", "calculateDimensionSlow");
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class#2", "drawU");
        // ... and getImageSvgSlow throws UOE("TEAVM4586") under isTeaVM
        // (swallowed upstream -> empty <image>): the !isTeaVM body (internal
        // exportDiagram as SVG) is fully WASI-capable here.
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class#3", "getImageSvgSlow");
        // ... and the RASTER variant getImageSlow throws UOE("TEAVM4585")
        // under isTeaVM (swallowed by drawU's catch -> missing PNG widget,
        // salt-032..035). The !isTeaVM body (internal exportDiagram as PNG ->
        // SImageIO.read) is WASI-capable here (ported raster pipeline:
        // Marlin/FreeType/zlib). Neutralized together with the SVG path.
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class#4", "getImageSlow");
        // FIX salt-032..035: embedded sub-diagrams must be rendered AND
        // dimensioned in the REAL output format, not StringBounderTeaVM's
        // hardcoded SVG (getFileFormat + matchesProperty). Otherwise drawU
        // draws the widget as PNG but calculateDimensionSlow measures it as
        // SVG => outer 1..3 px too large. getFileFormat()/matchesProperty()
        // -> EmbedFormat.
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class#5", "drawU~embedfmt");
        TARGETS.put("net/sourceforge/plantuml/EmbeddedDiagram.class#6", "calculateDimensionSlow~embedfmt");
        // 1.2026.6: SecurityProfile.init() forces INSECURE under isTeaVM ->
        // our SvgGraphics.svgImage took the svgImageUnsecure branch (INLINE
        // sub-svg) instead of the CLI's <image> data-URI (LEGACY profile by
        // default, env absent under wasm) -> salt-032..035 STRUCT_DIFFER.
        TARGETS.put("net/sourceforge/plantuml/security/SecurityProfile.class", "init");
        // 1.2026.6: the CrashImage constructor skips the source QR generation
        // (`if (!isTeaVM()) { FlashCodeFactory... exportFlashcode }`) - the
        // wasm crash panel lost the flashcode the CLI displays.
        // isTeaVM()->false rolls out the CLI path; the downstream chain is
        // made WASI-capable by the FlashCodeFactory (reflection -> direct new)
        // and FlashCodeUtilsZxing (ReentrantLock removed) overlays, see
        // MANIFEST crash-flashcode-wasm.
        TARGETS.put("net/sourceforge/plantuml/crash/CrashImage.class", "generateFlashcodeImage");
        // 1.2026.6: SvgSpriteParserFactory.create(List,Pragma,Map)
        // short-circuits `if (isTeaVM()) return new SvgNanoParser(...)` BEFORE
        // reading the selector - `!pragma svgparser sax` was therefore ignored
        // under wasm and gradient SVG sprites (svg-sprite 0/4) fell back on
        // the nano parser (gradients silently lost: empty <defs/>).
        // isTeaVM()->false rolls out getParserSelector: default "nano"
        // UNCHANGED (emoji/openiconic byte-identical as before), pragma sax ->
        // SvgSaxParser, backed under wasm by our mini SAX parser (shim
        // javax.xml.parsers.SaxMiniParser).
        TARGETS.put("net/sourceforge/plantuml/svg/parser/SvgSpriteParserFactory.class", "create");
        // `!import <archive>`: the guard threw "Cannot import" BEFORE
        // resolution; on the 1.2026.6 CLI an EXISTING file gives a SILENT
        // success (PathSystem.addImportFile = upstream no-op "Nothing right
        // now"). isTeaVM()->false rolls out the CLI path; the existence of a
        // path provided via `resources:` comes from the SFile overlay's
        // exists() delta. Missing file: same EaterException on both sides.
        TARGETS.put("net/sourceforge/plantuml/tim/TContext.class#4", "executeImport");
        TARGETS.put("net/sourceforge/plantuml/tim/TContext.class#5", "executeImport~importexists");
        // -Dsvek=true (passed by StripPlantumlDriver.java when a svek factory
        // is active). 1.2026.6: the old `throw UOE("TEAVM1676")` guard of
        // exportDiagramInternal is GONE; the new guard lives at the head of
        // CucaDiagram.getTextBlock: `if (isTeaVM()) maker = new
        // CucaDiagramFileMakerTeaVM(this)` - it routes to the upstream JS
        // port's maker instead of CucaDiagramFileMakerSvek (byte-exact CLI
        // path). isTeaVM()->false => normal svek maker ->
        // DotStringFactory.getSvg -> dot. getSvg itself keeps `if (isTeaVM())
        // return GraphVizjsTeaVMEngine.renderDotToSvg(...)` - we do NOT touch
        // that one (isTeaVM must stay true there).
        if ("true".equals(System.getProperty("svek"))) {
            TARGETS.put("net/atmp/CucaDiagram.class", "getTextBlock");
        }
        // -Dlayout.smetana=true (feature.layout.smetana axis): neutralizes the
        // `if (TeaVM.isTeaVM()) return ok;` guard in the middle of
        // CommandPragma.executeArg (right after the pragma-value define) which
        // deliberately IGNORES `!pragma layout {smetana,elk,vizjs,graphviz_dot}`
        // under TeaVM (historical browser context). Without this
        // neutralization, `setUseSmetana(true)` is NEVER reached -> useSmetana
        // stays false -> exportDiagramInternal picks svek despite the kept
        // Smetana branch. With isTeaVM()->false, the `layout smetana` pragma
        // flows to setUseSmetana(true) -> the Smetana maker is selected.
        // (`layout elk` -> setUseElk(true) but isUseElk() is forced false +
        // ELK branch removed => svek; no corpus uses elk.)
        if ("true".equals(System.getProperty("layout.smetana"))) {
            TARGETS.put("net/sourceforge/plantuml/command/CommandPragma.class", "executeArg");
        }
        // -Dseqtxt=true (feature.format.atxt|utxt axis): neutralizes the
        // `if (TeaVM.isTeaVM()) goto <graphic maker>` guard at the head of
        // SequenceDiagram.getSequenceDiagramPngMaker. Under TeaVM this guard
        // SKIPS the whole branch that picks SequenceDiagramTxtMaker
        // (ATXT/UTXT) / SequenceDiagramXmiMaker per FileFormat -> an ATXT
        // export would silently be rendered by the graphic maker (Puma2/Teoz,
        // PNG/SVG output) instead of the text char-grid. With
        // isTeaVM()->false, the ATXT/UTXT FileFormat routes to
        // SequenceDiagramTxtMaker. Gated on seqtxt: otherwise (svg-only
        // build) we would not make SequenceDiagramTxtMaker reachable (it
        // would pull the txt driver).
        // Unconditional: executeIncludesub STARTS with `if (isTeaVM()) return;`
        // - `!includesub file!SUB` was a SILENT no-op under wasm (found by
        // tests/ApiByteCases.java, includesub case). isTeaVM()->false rolls
        // the CLI branch: EaterIncludesub -> PathSystem.getFile (our shadow,
        // which serves the resources: dict) -> Sub.fromFile extraction.
        TARGETS.put("net/sourceforge/plantuml/tim/TContext.class#2", "executeIncludesub");
        // -Dembed.stdlib=true: the TContext CONSTRUCTOR registers the
        // %get_all_stdlib / %get_stdlib builtins (addStandardFunctions) ONLY
        // outside TeaVM (2 guards `if (!isTeaVM()) addFunction(...)`). With
        // the embedded stdlib, both legs (getAllFolderNames -> home.spm served
        // RAW by StdlibData, retrieve -> SpmChannel) are functional: flip both
        // sites (spec `addStandardFunctions=2`: all occurrences, exact count).
        if ("true".equals(System.getProperty("embed.stdlib"))) {
            TARGETS.put("net/sourceforge/plantuml/tim/TContext.class#3", "addStandardFunctions=2");
        }
        // -Dformat.eps=true (feature.format.eps axis): neutralize the
        // short-circuit `if (isTeaVM()) return getTeaVMDefinition();` heading
        // UFontImpl.getFamily. It bypasses the per-context switch, so the
        // EPS_TEXT text driver (EpsGraphicsMacroAndText.getPSName -> `findfont`
        // names) received the browser-port family string ("sans-serif")
        // instead of the AWT PostScript name the CLI prints
        // ("SansSerif.plain", shim java_awt.Font.getPSName). isTeaVM()->false
        // rolls the SAME per-context branches as the CLI for all contexts
        // (SVG/G2D included; corpus must stay byte-identical, which the full
        // measure run verifies).
        if ("true".equals(System.getProperty("format.eps"))) {
            TARGETS.put("net/sourceforge/plantuml/klimt/font/UFontImpl.class", "getFamily");
        }
        if ("true".equals(System.getProperty("seqtxt"))) {
            TARGETS.put("net/sourceforge/plantuml/sequencediagram/SequenceDiagram.class",
                    "getSequenceDiagramPngMaker");
            // -Dseqtxt=true: ALSO neutralizes the INVERSE-polarity guard in
            // DrawableSet.drawLineU22 (drawing of the vertical lifeline `|`):
            //   boolean isTxt = TeaVM.isTeaVM() ? false : ug instanceof UGraphicTxt;
            // Here isTeaVM() (folded to `true`) forces isTxt=FALSE -> for a
            // participant CREATED mid-diagram (`create`/`**`), the lifeline's
            // top (`start`) is computed by the GRAPHIC formula
            //   start += create - newpage1 + 2*magicMargin
            // instead of the ASCII formula `start = (int) create`. The two
            // yield a lifeline top at a slightly different Y which, quantized
            // into the character grid, lands ~2 rows lower -> the CLI draws
            // the future participant's `|` 2 rows BEFORE its creation box, we
            // left it blank (sequence-diagram-046/048/049). Neutralizing
            // isTeaVM()->false makes the `ug instanceof UGraphicTxt` branch
            // evaluate (= CLI behavior): under TeaVM the ATXT/UTXT maker does
            // use a UGraphicTxt -> isTxt=true -> ASCII formula `(int)create`
            // -> lifeline byte-identical to the CLI. SVG output unchanged (the
            // graphic path does not use UGraphicTxt). Gated seqtxt (this path
            // is only reachable if SequenceDiagramTxtMaker is).
            TARGETS.put("net/sourceforge/plantuml/sequencediagram/graphic/DrawableSet.class",
                    "drawLineU22");
            // -Dseqtxt=true: the CucaDiagramTxtMaker constructor (ATXT/UTXT of
            // cuca diagrams: class/object/state...) is ENTIRELY guarded
            // `if (!isTeaVM()) { body }` (browser context: posimo
            // GraphvizSolverB shells out to dot). Under wasm the
            // GraphvizRuntimeEnvironment facade is shadow-routed to the
            // embedded dot (same chain as svek): isTeaVM()->false rolls out
            // the real layout. Coupled with the un-emptying of createFilesTxt
            // (PatchSvekOnly, -Dseqtxt gate) which made the cuca-atxt output
            // EMPTY (0 bytes).
            TARGETS.put("net/sourceforge/plantuml/dot/CucaDiagramTxtMaker.class", "<init>");
        }
        // HColorGradient.getRGB(mapper, coeff, opaque) returns 0 (transparent
        // black) under isTeaVM instead of the interpolated color; only caller
        // = SpriteColor.toUImage (a [WxH/color] sprite composed on a gradient
        // background) -> pixels at 0, embedded PNG as RGBA instead of the
        // CLI's opaque RGB (proven in container: #Red-Green rectangle + color
        // sprite). The real branch (getColor().getRGB()) is pure color code.
        TARGETS.put("net/sourceforge/plantuml/klimt/color/HColorGradient.class", "getRGB");
        // INLINE <math>/<latex> work (vendored jlatexmath, called directly by
        // the TeXIconBuilder/ConverterSvg overlays): the 3 guards skipped the
        // AtomMath construction/drawing => formula LOST (CLI: PNG = raster
        // TeXIcon render; SVG = text fallback wrapped as data-uri, batik
        // absent). The real branches are WASI-capable (paintIcon ->
        // RasterGraphics2D, embedded jar resources).
        TARGETS.put("net/sourceforge/plantuml/klimt/creole/legacy/StripeSimple.class", "addMath");
        TARGETS.put("net/sourceforge/plantuml/klimt/creole/legacy/StripeLatex.class", "getAtom");
        TARGETS.put("net/sourceforge/plantuml/klimt/creole/atom/AtomMath.class", "drawU");
        // FIX math-003/006: the PNG CANVAS of svek diagrams was dimensioned
        // by the LimitFinder pass, whose UGraphic delegates matchesProperty to
        // the bounder; StringBounderTeaVM answers "SVG"=true HARDCODED =>
        // drawU drew the SVG FALLBACK there (204 px, source text) instead of
        // the real image => canvas +124 px of blank vs the CLI PNG. Same
        // remedy as the embedded sub-diagrams (salt-032..035):
        // matchesProperty -> EmbedFormat (real output format).
        // calculateDimensionSlow: same for its "TIKZ" test (LATEX path
        // parity).
        TARGETS.put("net/sourceforge/plantuml/klimt/creole/atom/AtomMath.class#2", "drawU~embedfmt");
        TARGETS.put("net/sourceforge/plantuml/klimt/creole/atom/AtomMath.class#3", "calculateDimensionSlow~embedfmt");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchTeaVmGuards <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        Map<String, Integer> done = new HashMap<>();
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);

        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                String name = e.getName();
                // A class can carry SEVERAL targets ("X.class" and
                // "X.class#2", ... keys): each method is applied in sequence.
                for (Map.Entry<String, String> t : TARGETS.entrySet()) {
                    String keyClass = t.getKey().split("#")[0];
                    if (!keyClass.equals(name)) continue;
                    int n = rewrite(data, t.getValue());
                    done.put(t.getKey(), n);
                    data = LAST_BYTES; // set by rewrite()
                }
                ZipEntry ne = new ZipEntry(name);
                zout.putNextEntry(ne);
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());

        for (Map.Entry<String, String> t : TARGETS.entrySet()) {
            Integer n = done.get(t.getKey());
            if (n == null)
                throw new IOException("PatchTeaVmGuards: target not found in jar: " + t.getKey());
            // Call-site swaps (~ suffix) may touch N>=1 occurrences; we only
            // require at least one rewrite.
            final boolean swap = t.getValue().contains("~");
            if (swap) {
                if (n < 1)
                    throw new IOException("PatchTeaVmGuards: no call site rewritten in "
                            + t.getKey() + "#" + t.getValue() + " - upstream changed?");
            } else if (n != 1 && !t.getValue().contains("=")) {
                throw new IOException("PatchTeaVmGuards: expected exactly 1 isTeaVM() guard in "
                        + t.getKey() + "#" + t.getValue() + ", found " + n + " - upstream changed?");
            }
            System.out.println("PatchTeaVmGuards: neutralized guard in " + t.getKey() + "#" + t.getValue());
        }
    }

    private static byte[] LAST_BYTES;

    // Method spec: "name" (all occurrences, main requires 1) or
    // "name=N" (all occurrences, exactly N expected - loud failure).
    private static int rewrite(byte[] classBytes, String methodSpec) {
        String method = methodSpec;
        // FIX: ~embedfmt suffix => reroutes StringBounder.getFileFormat() to
        // EmbedFormat.of(StringBounder) (real output format of sub-diagrams).
        boolean embedFmtSwap = method.endsWith("~embedfmt");
        if (embedFmtSwap) method = method.substring(0, method.length() - "~embedfmt".length());
        // `~importexists` mode: in the target method, SFile.exists() ->
        // UserResources.importExists(SFile) (existence of the paths provided
        // by the `resources:` arg, LOCAL to executeImport - a global exists()
        // in the SFile overlay changed the route of the theme cases).
        boolean importExistsSwap = method.endsWith("~importexists");
        if (importExistsSwap) method = method.substring(0, method.length() - "~importexists".length());
        int expected = -1;
        final int eq = method.indexOf('=');
        if (eq != -1) {
            expected = Integer.parseInt(method.substring(eq + 1));
            method = method.substring(0, eq);
        }
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        int rewrites = 0;
        for (MethodNode mn : cn.methods) {
            if (!method.equals(mn.name)) continue;
            for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; ) {
                AbstractInsnNode next = insn.getNext();
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode m = (MethodInsnNode) insn;
                    if (importExistsSwap) {
                        if (m.getOpcode() == Opcodes.INVOKEVIRTUAL
                                && "net/sourceforge/plantuml/security/SFile".equals(m.owner)
                                && "exists".equals(m.name)
                                && "()Z".equals(m.desc)) {
                            m.setOpcode(Opcodes.INVOKESTATIC);
                            m.owner = "org/plantumlwasm/runtime/UserResources";
                            m.name = "importExists";
                            m.desc = "(Lnet/sourceforge/plantuml/security/SFile;)Z";
                            m.itf = false;
                            rewrites++;
                        }
                    } else if (embedFmtSwap) {
                        if (m.getOpcode() == Opcodes.INVOKEINTERFACE
                                && "net/sourceforge/plantuml/klimt/font/StringBounder".equals(m.owner)
                                && "getFileFormat".equals(m.name)
                                && "()Lnet/sourceforge/plantuml/FileFormat;".equals(m.desc)) {
                            m.setOpcode(Opcodes.INVOKESTATIC);
                            m.owner = "org/plantumlwasm/runtime/EmbedFormat";
                            m.name = "of";
                            m.desc = "(Lnet/sourceforge/plantuml/klimt/font/StringBounder;)"
                                    + "Lnet/sourceforge/plantuml/FileFormat;";
                            m.itf = false;
                            rewrites++;
                        } else if (m.getOpcode() == Opcodes.INVOKEINTERFACE
                                && "net/sourceforge/plantuml/klimt/font/StringBounder".equals(m.owner)
                                && "matchesProperty".equals(m.name)
                                && "(Ljava/lang/String;)Z".equals(m.desc)) {
                            m.setOpcode(Opcodes.INVOKESTATIC);
                            m.owner = "org/plantumlwasm/runtime/EmbedFormat";
                            m.name = "matches";
                            m.desc = "(Lnet/sourceforge/plantuml/klimt/font/StringBounder;"
                                    + "Ljava/lang/String;)Z";
                            m.itf = false;
                            rewrites++;
                        } else if (m.getOpcode() == Opcodes.INVOKEINTERFACE
                                && "net/sourceforge/plantuml/klimt/drawing/UGraphic".equals(m.owner)
                                && "matchesProperty".equals(m.name)
                                && "(Ljava/lang/String;)Z".equals(m.desc)) {
                            // AtomMath.drawU queries the UGraphic (which
                            // delegates to the bounder): same swap, UGraphic
                            // overload.
                            m.setOpcode(Opcodes.INVOKESTATIC);
                            m.owner = "org/plantumlwasm/runtime/EmbedFormat";
                            m.name = "matchesUg";
                            m.desc = "(Lnet/sourceforge/plantuml/klimt/drawing/UGraphic;"
                                    + "Ljava/lang/String;)Z";
                            m.itf = false;
                            rewrites++;
                        }
                    } else if (m.getOpcode() == Opcodes.INVOKESTATIC
                            && TEAVM.equals(m.owner)
                            && "isTeaVM".equals(m.name)
                            && "()Z".equals(m.desc)) {
                        mn.instructions.set(insn, new InsnNode(Opcodes.ICONST_0));
                        rewrites++;
                    }
                }
                insn = next;
            }
        }
        if (expected != -1 && rewrites != expected)
            throw new RuntimeException("PatchTeaVmGuards: " + methodSpec + " expects "
                    + expected + " isTeaVM() sites, found " + rewrites + " (upstream changed?)");
        if (rewrites == 0) {
            LAST_BYTES = classBytes;
            return 0;
        }
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        LAST_BYTES = cw.toByteArray();
        return rewrites;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
