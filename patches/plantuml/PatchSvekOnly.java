// PROVENANCE: home-grown glue (ASM pass), same technique as PatchNoopMethods /
// PatchTeaVmGuards. Category: GLUE (build). See patches/MANIFEST.md (svek-only-layout).
//
// Forces the svek layout path (dot/Graphviz) for cuca diagrams.
//
// CucaDiagram.exportDiagramInternal selects the maker like this:
//     if (isUseElk())          maker = new CucaDiagramFileMakerElk(this);
//     else if (isUseSmetana()) maker = new CucaDiagramFileMakerSmetana(this);
//     else                     maker = new CucaDiagramFileMakerSvek(this);
// Since isUseElk()/isUseSmetana() are not compile-time constants, merely
// rewriting the accessors to `return false` is NOT ENOUGH: TeaVM's
// reachability analysis still sees the `new CucaDiagramFileMakerElk/Smetana(...)`
// in exportDiagramInternal's bytecode and pulls the ELK subgraphs (reflection
// proxy -> Method.getParameters() absent under WASI) + Smetana (sdot ->
// ReentrantLock absent). So we REWRITE the selection itself.
//
// TWO MODES:
//
//   (1) DEFAULT (svek-only) - The span
//       [ALOAD this ; INVOKEVIRTUAL isUseElk ... NEW Svek ... ASTORE] is
//       replaced by the UNCONDITIONAL instantiation
//       `new CucaDiagramFileMakerSvek(this)`. No reference to the
//       ELK/Smetana makers remains => they are tree-shaken. We ALSO force
//       isUseElk()/isUseSmetana() -> false (defense in depth; a single
//       active layout path).
//
//   (2) -Dlayout.smetana=true (feature.layout.smetana axis) - We remove ONLY
//       the ELK branch (`if (isUseElk()) new CucaDiagramFileMakerElk(...)`,
//       span [ALOAD this isUseElk ... GOTO] included), because ELK pulls a
//       reflection proxy (Method.getParameters() absent under WASI). We LEAVE
//       INTACT the `else if (isUseSmetana()) new MakerSmetana(...) else new
//       MakerSvek(...)` => the `!pragma layout smetana` pragma (read by
//       isUseSmetana() -> useSmetana field) picks Smetana, otherwise svek
//       (default, byte-identical to mode 1 for diagrams WITHOUT the pragma).
//       We force isUseElk() -> false but NOT isUseSmetana() (which must read
//       the pragma). The Smetana codegen bug (areturn->athrow) is fixed AT
//       THE SOURCE in the TeaVM patch (emulatedTry fix; the old
//       FixSmetanaReturn postprocess surgery was removed). See
//       docs/configurability.md (feature.layout.smetana),
//       patches/MANIFEST.md (svek-only-layout).
//
// Applied ONLY when a svek factory is active (strip gate). Loud failure if a
// target is missing (upstream changed the layout default).
//
// Usage: java [-Dlayout.smetana=true] PatchSvekOnly <in.jar> <out.jar>   (in may == out)

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchSvekOnly {

    // -Dlayout.smetana=true: feature.layout.smetana axis. We do NOT force
    // isUseSmetana()->false and we keep the Smetana branch of the maker
    // selection (only the ELK branch is removed) => `!pragma layout smetana`
    // routes to Smetana, otherwise svek (default byte-identical to
    // svek-only mode).
    static final boolean SMETANA_LAYOUT = Boolean.getBoolean("layout.smetana");

    // feature.format.{xmi,scxml,graphml} axes: when one of these formats is
    // compiled, its dedicated export path in CucaDiagram.exportDiagramInternal
    // (createFilesXmi / createFilesScxml / createFilesGraphml) MUST survive -
    // otherwise the export lands on an empty body (`return`) and produces 0
    // bytes. By default (format OFF) we empty them so as not to pull
    // reflection (XMI Script variant getDeclaredMethods, absent under WASI)
    // nor the XML drivers.
    static final boolean FORMAT_XMI     = Boolean.getBoolean("format.xmi");
    static final boolean FORMAT_SCXML   = Boolean.getBoolean("format.scxml");
    static final boolean FORMAT_GRAPHML = Boolean.getBoolean("format.graphml");

    static final String TITLED = "net/sourceforge/plantuml/TitledDiagram.class";
    // svek-only mode: force both isUseElk AND isUseSmetana. smetana-layout
    // mode: ELK only (Smetana must read the pragma).
    static final List<String> ACCESSORS = SMETANA_LAYOUT
            ? Arrays.asList("isUseElk")
            : Arrays.asList("isUseElk", "isUseSmetana");

    static final String CUCA = "net/atmp/CucaDiagram.class";
    // 1.2026.6: the maker selection moved from exportDiagramInternal to
    // getTextBlock(int, FileFormatOption), preceded by a branch
    // `if (isTeaVM()) maker = new CucaDiagramFileMakerTeaVM(this)` (upstream
    // JS port) which we ALSO excise (same reachability logic as ELK:
    // neutralizing the test is not enough, the NEW would stay linked).
    static final String CUCA_METHOD = "getTextBlock";
    static final String SVEK_MAKER = "net/sourceforge/plantuml/svek/CucaDiagramFileMakerSvek";
    static final String ELK_MAKER = "net/sourceforge/plantuml/elk/CucaDiagramFileMakerElk";
    static final String TEAVM_MAKER = "net/sourceforge/plantuml/svek/CucaDiagramFileMakerTeaVM";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchSvekOnly <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean titledSeen = false, cucaSeen = false, cucaPatched = false;
        int accPatched = 0;
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);

        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TITLED.equals(e.getName())) {
                    titledSeen = true;
                    int[] n = {0};
                    data = forceFalse(data, n);
                    accPatched = n[0];
                } else if (CUCA.equals(e.getName())) {
                    cucaSeen = true;
                    data = rewriteMakerSelection(data);
                    cucaPatched = true;
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());

        if (!titledSeen) throw new IOException("PatchSvekOnly: target class not found: " + TITLED);
        if (accPatched != ACCESSORS.size())
            throw new IOException("PatchSvekOnly: expected " + ACCESSORS.size()
                    + " accessors (isUseElk/isUseSmetana), patched " + accPatched + " - upstream changed?");
        if (!cucaSeen) throw new IOException("PatchSvekOnly: target class not found: " + CUCA);
        if (!cucaPatched) throw new IOException("PatchSvekOnly: maker selection not rewritten in " + CUCA);
        if (SMETANA_LAYOUT)
            System.out.println("PatchSvekOnly: layout.smetana ON: forced isUseElk() -> false + "
                    + "removed ELK branch (Smetana/svek selection kept; pragma decides)");
        else
            System.out.println("PatchSvekOnly: forced isUseElk()/isUseSmetana() -> false + maker -> svek-only");
    }

    // Rewrites exportDiagramInternal's maker selection into an unconditional
    // `new CucaDiagramFileMakerSvek(this)`. We locate the INVOKEVIRTUAL
    // isUseElk() and the ASTORE following the NEW Svek <init>, and replace the
    // whole span with NEW Svek / DUP / ALOAD 0 / INVOKESPECIAL / ASTORE.
    // Void non-SVG export methods (XMI/SCXML/GraphML/Txt) reached from
    // exportDiagramInternal by branching on fileFormat (non-constant =>
    // linked). Their subgraphs pull reflection (XMI getDeclaredMethods,
    // absent under WASI). We empty them: only the SVG/svek path stays
    // relevant (feature.format.svg axis, see PatchSvgOnly on the
    // ImageBuilder side). createFilesTxt is only emptied if the atxt/utxt
    // axis (-Dseqtxt) is OFF: the ASCII output of cuca diagrams
    // (class/state...) goes through CucaDiagramTxtMaker (posimo layout via
    // the Graphviz facade, shadow-routed to the embedded dot) and the txt
    // driver is already linked by the sequence path when the axis is ON.
    // Axis OFF, keeping this body would pull the txt driver on the cuca
    // side. The XML exports (XMI/SCXML/GraphML) are only emptied IF their
    // format is not compiled: a format ON keeps its maker (the link then
    // pulls the wanted XML driver).
    static final boolean FORMAT_SEQTXT = Boolean.getBoolean("seqtxt");
    static final List<String> CUCA_VOID_NOOP = buildVoidList();
    private static List<String> buildVoidList() {
        java.util.List<String> l = new java.util.ArrayList<>();
        if (!FORMAT_SEQTXT) l.add("createFilesTxt");
        if (!FORMAT_GRAPHML) l.add("createFilesGraphml");
        if (!FORMAT_XMI)     l.add("createFilesXmi");
        if (!FORMAT_SCXML)   l.add("createFilesScxml");
        return l;
    }

    private static byte[] rewriteMakerSelection(byte[] classBytes) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        boolean any = false;
        // 1) Empty the non-SVG (void) exports reached by format branching.
        int voided = 0;
        for (MethodNode mn : cn.methods) {
            if (CUCA_VOID_NOOP.contains(mn.name) && mn.desc.endsWith(")V")) {
                mn.instructions.clear();
                if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
                if (mn.localVariables != null) mn.localVariables.clear();
                mn.instructions.add(new InsnNode(Opcodes.RETURN));
                mn.maxStack = 0;
                voided++;
            }
        }
        if (voided != CUCA_VOID_NOOP.size())
            throw new RuntimeException("PatchSvekOnly: expected " + CUCA_VOID_NOOP.size()
                    + " non-SVG export methods, voided " + voided + " - upstream changed?");
        // 2) Maker selection.
        //   - DEFAULT: collapsed into an unconditional `new CucaDiagramFileMakerSvek(this)`.
        //   - layout.smetana: only the ELK branch is removed; the `else if
        //     (isUseSmetana()) ... else ...` stays, so the pragma picks Smetana/svek.
        for (MethodNode mn : cn.methods) {
            if (!CUCA_METHOD.equals(mn.name)) continue;
            removeTeaVmMakerBranch(mn);
            if (SMETANA_LAYOUT) rewriteElkBranchOnly(mn);
            else rewriteToSvekUnconditional(mn);
            any = true;
        }
        if (!any) throw new RuntimeException("PatchSvekOnly: " + CUCA_METHOD + " not found");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    // DEFAULT (svek-only): replaces the span
    // [ALOAD 0 ; isUseElk() ... NEW Svek ... ASTORE] with an unconditional
    // `new MakerSvek(this)`. No reference to the ELK/Smetana makers remains
    // -> tree-shaken.
    private static void rewriteToSvekUnconditional(MethodNode mn) {
        AbstractInsnNode[] arr = mn.instructions.toArray();
        int elkCall = -1, svekNew = -1, astoreAfter = -1, astoreVar = -1;
        for (int i = 0; i < arr.length; i++) {
            AbstractInsnNode in = arr[i];
            if (in.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && in instanceof MethodInsnNode
                    && "isUseElk".equals(((MethodInsnNode) in).name)) {
                elkCall = i;
            }
            if (in.getOpcode() == Opcodes.NEW && in instanceof TypeInsnNode
                    && SVEK_MAKER.equals(((TypeInsnNode) in).desc)) {
                svekNew = i;
                for (int j = i + 1; j < arr.length; j++) {
                    if (arr[j].getOpcode() == Opcodes.ASTORE) {
                        astoreAfter = j;
                        astoreVar = ((VarInsnNode) arr[j]).var;
                        break;
                    }
                }
                break;
            }
        }
        if (elkCall < 0 || svekNew < 0 || astoreAfter < 0)
            throw new RuntimeException("PatchSvekOnly: maker-selection pattern not found in "
                    + CUCA_METHOD + " (elkCall=" + elkCall + " svekNew=" + svekNew
                    + " astore=" + astoreAfter + ")");
        int spanStart = elkCall - 1;
        if (arr[spanStart].getOpcode() != Opcodes.ALOAD
                || ((VarInsnNode) arr[spanStart]).var != 0)
            throw new RuntimeException("PatchSvekOnly: expected ALOAD 0 before isUseElk()");
        AbstractInsnNode after = arr[astoreAfter].getNext();
        for (int k = astoreAfter; k >= spanStart; k--)
            mn.instructions.remove(arr[k]);
        InsnList repl = new InsnList();
        repl.add(new TypeInsnNode(Opcodes.NEW, SVEK_MAKER));
        repl.add(new InsnNode(Opcodes.DUP));
        repl.add(new VarInsnNode(Opcodes.ALOAD, 0));
        repl.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, SVEK_MAKER,
                "<init>", "(Lnet/atmp/CucaDiagram;)V", false));
        repl.add(new VarInsnNode(Opcodes.ASTORE, astoreVar));
        mn.instructions.insertBefore(after, repl);
    }

    // layout.smetana: removes ONLY the ELK branch
    // [ALOAD 0 ; isUseElk() ; IFEQ L ; NEW Elk ; DUP ; ALOAD 0 ; INVOKESPECIAL ;
    //  ASTORE ; GOTO end] and leaves the `else if (isUseSmetana()) NEW
    //  Smetana ... else NEW Svek ...` intact. After removal, the flow falls
    // directly onto the isUseSmetana() branch's ALOAD 0. The NEW Elk
    // disappears from the bytecode => the ELK maker (reflection ->
    // Method.getParameters() absent WASI) is tree-shaken; Smetana/svek stay
    // reachable, chosen at runtime by the pragma.
    // 1.2026.6: excises the `if (isTeaVM()) maker = new
    // CucaDiagramFileMakerTeaVM(this)` branch at the head of getTextBlock.
    // Span: [condition push (ICONST_0 if PatchTeaVmGuards ran before,
    // otherwise INVOKESTATIC isTeaVM) ; IFEQ ; NEW TeaVM-maker ; ... ;
    // ASTORE ; GOTO]. Without excision, the NEW would stay in the bytecode
    // and TeaVM would link the upstream JS port's maker (SvgGraphicsTeaVM &
    // co, unlinkable under WASI).
    private static void removeTeaVmMakerBranch(MethodNode mn) {
        AbstractInsnNode[] arr = mn.instructions.toArray();
        int newIdx = -1;
        for (int i = 0; i < arr.length; i++)
            if (arr[i].getOpcode() == Opcodes.NEW && arr[i] instanceof TypeInsnNode
                    && TEAVM_MAKER.equals(((TypeInsnNode) arr[i]).desc)) { newIdx = i; break; }
        if (newIdx < 0)
            throw new RuntimeException("PatchSvekOnly: NEW " + TEAVM_MAKER
                    + " missing from " + CUCA_METHOD + " - upstream changed?");
        // Walk up: IFEQ then the condition push right before (skipping the
        // ASM virtual nodes: labels/lines/frames, opcode -1).
        int ifeq = -1;
        for (int i = newIdx - 1; i >= 0 && i >= newIdx - 8; i--)
            if (arr[i].getOpcode() == Opcodes.IFEQ) { ifeq = i; break; }
        if (ifeq < 1)
            throw new RuntimeException("PatchSvekOnly: IFEQ expected before NEW TeaVM-maker");
        int condPush = -1;
        for (int i = ifeq - 1; i >= 0; i--) {
            if (arr[i].getOpcode() < 0) continue;
            condPush = i;
            break;
        }
        boolean pushOk = arr[condPush].getOpcode() == Opcodes.ICONST_0
                || (arr[condPush].getOpcode() == Opcodes.INVOKESTATIC
                    && arr[condPush] instanceof MethodInsnNode
                    && "isTeaVM".equals(((MethodInsnNode) arr[condPush]).name));
        if (!pushOk)
            throw new RuntimeException("PatchSvekOnly: unexpected condition push before IFEQ ("
                    + arr[condPush].getOpcode() + ")");
        // Walk down: the maker's ASTORE then the branch-exit GOTO (skipping
        // the ASM virtual nodes: labels/lines/frames, opcode -1).
        int astore = -1;
        for (int j = newIdx + 1; j < arr.length && j <= newIdx + 12; j++)
            if (arr[j].getOpcode() == Opcodes.ASTORE) { astore = j; break; }
        int gotoIdx = -1;
        if (astore > 0)
            for (int j = astore + 1; j < arr.length && j <= astore + 6; j++) {
                if (arr[j].getOpcode() < 0) continue;
                if (arr[j].getOpcode() == Opcodes.GOTO) gotoIdx = j;
                break;
            }
        if (astore < 0 || gotoIdx < 0)
            throw new RuntimeException("PatchSvekOnly: ASTORE+GOTO expected after NEW TeaVM-maker");
        for (int k = gotoIdx; k >= condPush; k--)
            mn.instructions.remove(arr[k]);
        System.out.println("PatchSvekOnly: CucaDiagramFileMakerTeaVM branch excised from " + CUCA_METHOD);
    }

    private static void rewriteElkBranchOnly(MethodNode mn) {
        AbstractInsnNode[] arr = mn.instructions.toArray();
        int elkCall = -1, elkNew = -1, astoreAfter = -1;
        for (int i = 0; i < arr.length; i++) {
            AbstractInsnNode in = arr[i];
            if (in.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && in instanceof MethodInsnNode
                    && "isUseElk".equals(((MethodInsnNode) in).name)) {
                elkCall = i;
            }
            if (in.getOpcode() == Opcodes.NEW && in instanceof TypeInsnNode
                    && ELK_MAKER.equals(((TypeInsnNode) in).desc)) {
                elkNew = i;
                // The maker's ASTORE follows MakerElk's INVOKESPECIAL <init>.
                for (int j = i + 1; j < arr.length; j++) {
                    if (arr[j].getOpcode() == Opcodes.ASTORE) { astoreAfter = j; break; }
                }
                break;
            }
        }
        if (elkCall < 0 || elkNew < 0 || astoreAfter < 0)
            throw new RuntimeException("PatchSvekOnly: ELK branch pattern not found in "
                    + CUCA_METHOD + " (elkCall=" + elkCall + " elkNew=" + elkNew
                    + " astore=" + astoreAfter + ")");
        // The `this` loaded right before isUseElk: ALOAD 0.
        int spanStart = elkCall - 1;
        if (arr[spanStart].getOpcode() != Opcodes.ALOAD
                || ((VarInsnNode) arr[spanStart]).var != 0)
            throw new RuntimeException("PatchSvekOnly: expected ALOAD 0 before isUseElk()");
        // After the ELK branch's ASTORE comes a GOTO (jump to the common
        // continuation, after the svek block): it belongs to the branch being
        // removed.
        int spanEnd = astoreAfter;
        AbstractInsnNode g = arr[astoreAfter].getNext();
        while (g != null && (g.getType() == AbstractInsnNode.LABEL
                || g.getType() == AbstractInsnNode.LINE
                || g.getType() == AbstractInsnNode.FRAME)) g = g.getNext();
        if (g == null || g.getOpcode() != Opcodes.GOTO)
            throw new RuntimeException("PatchSvekOnly: expected GOTO after ELK astore");
        // Index of the GOTO in arr.
        for (int i = astoreAfter + 1; i < arr.length; i++) {
            if (arr[i] == g) { spanEnd = i; break; }
        }
        // Remove [spanStart .. spanEnd] (ALOAD0 isUseElk IFEQ ... NEW Elk ... ASTORE GOTO).
        // The IFEQ targeted the isUseSmetana branch's label; since the flow
        // now falls onto it naturally (the IFEQ is removed), the label stays
        // valid.
        for (int k = spanEnd; k >= spanStart; k--)
            mn.instructions.remove(arr[k]);
    }

    private static byte[] forceFalse(byte[] classBytes, int[] count) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (ACCESSORS.contains(mn.name) && "()Z".equals(mn.desc)) {
                mn.instructions.clear();
                if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
                if (mn.localVariables != null) mn.localVariables.clear();
                mn.instructions.add(new InsnNode(Opcodes.ICONST_0));
                mn.instructions.add(new InsnNode(Opcodes.IRETURN));
                mn.maxStack = 1;
                count[0]++;
            }
        }
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
