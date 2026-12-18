// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
//
// Generalizes the old PatchSvgOnly. Rewrites (1.2026.6: the dispatch moved
// from net.atmp.ImageBuilder to net.sourceforge.plantuml.core.TextBlockExporter)
//   net.sourceforge.plantuml.core.TextBlockExporter.createUGraphic(XDimension2D, double)
// to KEEP only the branches of the COMPILED output formats (feature.format.*
// axis, list passed as -Dformats=svg,png,...). The original switch dispatches
// on FileFormat.ordinal() to createUGraphicPNG / createUGraphicSVG /
// UGraphicEps / UGraphicHtml5 / UGraphicVdx / UGraphicTikz / UGraphicBraille /
// UGraphicTxt / UGraphicDebug. Each disabled branch is PHYSICALLY removed
// from the method body (not merely made unreachable by control flow): TeaVM
// scans every instruction of a reachable method, dead code included, so a
// `new UGraphicEps` left in place would keep the EPS driver linked. By
// removing the instruction, the driver's subtree becomes unreferenced ->
// tree-shaken.
//
// Rewritten body (v6 locals: this=0, dim=1, scaleFactor=double@2) - the
// preamble REPRODUCES the upstream v6 one, because the case blocks read
// their locals there:
//   astore 4 = fileFormatOption.getColorMapper()
//   astore 5 = (pragma != null ? pragma : Pragma.createEmpty())
//   astore 6 = fileFormatOption.getFileFormat()   (our dispatch local)
//   for each ENABLED format token, in switch order:
//       aload 6 ; getstatic FileFormat.<C> ; if_acmpne SKIP ;
//       <verbatim branch> ; SKIP:
//     (enum identity comparison; a historical by-NAME comparison worked
//      around a TeaVM miscompile of getstatic+if_acmpne under lazy classinit,
//      fixed at the source by the teavm patch's Fix B)
//     (one token can cover several constants: png={PNG,PNG_EMPTY,RAW},
//      svg={SVG,SVG_DETERMINISTIC,NULL}, eps={EPS,EPS_TEXT},
//      latex={LATEX,LATEX_DETERMINISTIC,LATEX_NO_PREAMBLE}, atxt={UTXT,ATXT}...)
//   end: throw new UnsupportedOperationException(ff.toString())
//
// The branch instructions are COPIED verbatim from the original switch (same
// constructors/arguments, same locals) => rendering byte-identical to the CLI
// for the kept formats. Loud failure if the upstream switch changed shape.
//
// token -> FileFormat constants -> switch case mapping (validated on
// 1.2026.6, see TextBlockExporter$1 SwitchMap, 18 cases):
//   png    -> PNG, PNG_EMPTY, RAW                      (createUGraphicPNG)
//   svg    -> SVG, SVG_DETERMINISTIC, NULL             (createUGraphicSVG - all
//             3 share the SAME block; NULL followed the default-throw in v2)
//   pdf    -> PDF                                      (feature.format.pdf axis, OpenPDF)
//   eps    -> EPS, EPS_TEXT                            (UGraphicEps)
//   html5  -> HTML5                                    (UGraphicHtml5)
//   vdx    -> VDX                                      (UGraphicVdx)
//   latex  -> LATEX, LATEX_DETERMINISTIC, LATEX_NO_PREAMBLE (UGraphicTikz)
//   braille-> BRAILLE_PNG                              (UGraphicBraille)
//   atxt   -> UTXT, ATXT                               (UGraphicTxt)  [utxt = alias]
//   debug  -> DEBUG                                    (UGraphicDebug)
//
// Usage: java -Dformats=svg[,png,...] PatchFormatKeep <in.jar> <out.jar>

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchFormatKeep {

    private static final String TARGET = "net/sourceforge/plantuml/core/TextBlockExporter.class";
    private static final String OWNER = "net/sourceforge/plantuml/core/TextBlockExporter";
    private static final String FFO = "net/sourceforge/plantuml/FileFormatOption";
    private static final String FF = "net/sourceforge/plantuml/FileFormat";
    private static final String PRAGMA = "net/sourceforge/plantuml/skin/Pragma";
    private static final String M_NAME = "createUGraphic";
    private static final String M_DESC =
            "(Lnet/sourceforge/plantuml/klimt/geom/XDimension2D;D)"
            + "Lnet/sourceforge/plantuml/klimt/drawing/UGraphic;";

    // format token -> list of FileFormat constants (in switch order).
    private static final Map<String, String[]> TOKEN_CONSTS = new HashMap<>();
    static {
        TOKEN_CONSTS.put("png",     new String[]{"PNG", "PNG_EMPTY", "RAW"});
        // v6: SVG_DETERMINISTIC and NULL share the SVG block (createUGraphicSVG).
        TOKEN_CONSTS.put("svg",     new String[]{"SVG", "SVG_DETERMINISTIC", "NULL"});
        TOKEN_CONSTS.put("pdf",     new String[]{"PDF"});
        TOKEN_CONSTS.put("eps",     new String[]{"EPS", "EPS_TEXT"});
        TOKEN_CONSTS.put("html5",   new String[]{"HTML5"});
        TOKEN_CONSTS.put("vdx",     new String[]{"VDX"});
        TOKEN_CONSTS.put("latex",   new String[]{"LATEX", "LATEX_DETERMINISTIC", "LATEX_NO_PREAMBLE"});
        // 1.2026.6: the braille pipeline does a DOUBLE export (UGraphicBraille.
        // writeToStream -> TextBlockExporter.builder(BrailleDrawer, PNG)): the
        // switch's PNG branch is REQUIRED by braille, otherwise UOE("PNG")
        // when writing the grid.
        TOKEN_CONSTS.put("braille", new String[]{"BRAILLE_PNG", "PNG", "PNG_EMPTY", "RAW"});
        // atxt and utxt share the txt driver (UGraphicTxt); merged.
        TOKEN_CONSTS.put("atxt",    new String[]{"UTXT", "ATXT"});
        TOKEN_CONSTS.put("utxt",    new String[]{"UTXT", "ATXT"});
        TOKEN_CONSTS.put("debug",   new String[]{"DEBUG"});
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchFormatKeep <in.jar> <out.jar>");
            System.exit(2);
        }
        String fmtProp = System.getProperty("formats", "svg").trim();
        if (fmtProp.isEmpty()) fmtProp = "svg";
        Set<String> keepConsts = new LinkedHashSet<>();
        Set<String> keepTokens = new LinkedHashSet<>();
        for (String raw : fmtProp.split(",")) {
            String tok = raw.trim().toLowerCase();
            if (tok.isEmpty()) continue;
            String[] consts = TOKEN_CONSTS.get(tok);
            if (consts == null)
                throw new IllegalArgumentException("PatchFormatKeep: unknown format '" + tok
                        + "' (expected: " + TOKEN_CONSTS.keySet() + ")");
            keepTokens.add(tok);
            for (String c : consts) keepConsts.add(c);
        }
        if (keepConsts.isEmpty()) keepConsts.add("SVG");

        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean[] done = {false};
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, keepConsts, done);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());
        if (!done[0])
            throw new IOException("PatchFormatKeep: " + OWNER + "#" + M_NAME + M_DESC
                    + " not found - upstream ImageBuilder changed?");
        System.out.println("PatchFormatKeep: kept format branches " + keepTokens
                + " (constants " + keepConsts + "), dropped the rest");
    }

    private static byte[] patch(byte[] classBytes, Set<String> keepConsts, boolean[] done) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if (!(M_NAME.equals(mn.name) && M_DESC.equals(mn.desc))) continue;
            rewrite(mn, keepConsts);
            done[0] = true;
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

    private static void rewrite(MethodNode mn, Set<String> keepConsts) {
        // 1. Locate the switch (tableswitch or lookupswitch) dispatching the format.
        AbstractInsnNode sw = null;
        for (AbstractInsnNode in : mn.instructions.toArray()) {
            if (in instanceof TableSwitchInsnNode || in instanceof LookupSwitchInsnNode) {
                sw = in; break;
            }
        }
        if (sw == null)
            throw new RuntimeException("PatchFormatKeep: format switch not found in "
                    + OWNER + "#" + M_NAME + " - upstream changed?");

        List<LabelNode> caseLabels = new ArrayList<>();
        LabelNode dflt;
        if (sw instanceof TableSwitchInsnNode) {
            TableSwitchInsnNode t = (TableSwitchInsnNode) sw;
            caseLabels.addAll(t.labels);
            dflt = t.dflt;
        } else {
            LookupSwitchInsnNode l = (LookupSwitchInsnNode) sw;
            caseLabels.addAll(l.labels);
            dflt = l.dflt;
        }

        // 2. For each distinct case label, slice the branch block (from the
        //    label to the first ARETURN/ATHROW inclusive).
        InsnList insns = mn.instructions;
        Map<LabelNode, List<AbstractInsnNode>> blocks = new HashMap<>();
        Set<LabelNode> distinct = new LinkedHashSet<>(caseLabels);
        for (LabelNode lbl : distinct) {
            blocks.put(lbl, sliceBranch(insns, lbl));
        }

        // 3. Determine, for each case-index -> FileFormat constant -> label,
        //    via the synthetic SwitchMap of ImageBuilder$1. Rather than
        //    re-reading that class, we rely on the locked case->constant
        //    mapping. The tableswitch runs 1..N; index i (1-based) matches
        //    the SwitchMap constant (see header). A branch is kept if AT
        //    LEAST one of its constants is requested.
        // case-index mapping (1-based, TextBlockExporter$1 SwitchMap order,
        // 1.2026.6, read off javap) -> constant:
        String[] caseConst = {
            null,          // 0 (unused: tableswitch 1..18)
            "PNG",         // 1
            "PNG_EMPTY",   // 2
            "RAW",         // 3
            "SVG",         // 4
            "SVG_DETERMINISTIC", // 5
            "NULL",        // 6
            "PDF",         // 7
            "EPS",         // 8
            "EPS_TEXT",    // 9
            "HTML5",       // 10
            "VDX",         // 11
            "LATEX",       // 12
            "LATEX_DETERMINISTIC", // 13
            "LATEX_NO_PREAMBLE",   // 14
            "BRAILLE_PNG", // 15
            "UTXT",        // 16
            "ATXT",        // 17
            "DEBUG",       // 18
        };
        int lo;
        if (sw instanceof TableSwitchInsnNode) {
            lo = ((TableSwitchInsnNode) sw).min;
        } else {
            lo = 1; // lookupswitch: assume 1..N like the expected tableswitch
        }
        if (lo != 1 || caseLabels.size() != 18)
            throw new RuntimeException("PatchFormatKeep: unexpected switch shape (min=" + lo
                    + ", cases=" + caseLabels.size() + ") - upstream changed, revalidate the mapping");

        // Each requested constant points at a case label (PNG/PNG_EMPTY/RAW
        // point at the same block); one `if (ff == C)` is emitted per kept
        // constant.
        Map<String, LabelNode> constToLabel = new HashMap<>();
        for (int i = 0; i < caseLabels.size(); i++) {
            String cn = caseConst[i + 1];
            constToLabel.put(cn, caseLabels.get(i));
        }

        // 4. Rebuild the body. The preamble REPRODUCES upstream v6 (the case
        //    blocks read colorMapper from local 4 and pragma from local 5).
        InsnList body = new InsnList();
        // local 4 = colorMapper
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, OWNER, "fileFormatOption", "L" + FFO + ";"));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FFO, "getColorMapper",
                "()Lnet/sourceforge/plantuml/klimt/color/ColorMapper;", false));
        body.add(new VarInsnNode(Opcodes.ASTORE, 4));
        // local 5 = pragma != null ? pragma : Pragma.createEmpty()
        LabelNode lblNonNull = new LabelNode(), lblStore = new LabelNode();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, OWNER, "pragma", "L" + PRAGMA + ";"));
        body.add(new JumpInsnNode(Opcodes.IFNULL, lblNonNull));
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, OWNER, "pragma", "L" + PRAGMA + ";"));
        body.add(new JumpInsnNode(Opcodes.GOTO, lblStore));
        body.add(lblNonNull);
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PRAGMA, "createEmpty",
                "()L" + PRAGMA + ";", false));
        body.add(lblStore);
        body.add(new VarInsnNode(Opcodes.ASTORE, 5));
        // local 6 = fileFormat (ff), our dispatch local
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new FieldInsnNode(Opcodes.GETFIELD, OWNER, "fileFormatOption", "L" + FFO + ";"));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FFO, "getFileFormat",
                "()L" + FF + ";", false));
        body.add(new VarInsnNode(Opcodes.ASTORE, 6));

        // For each case-index in order, if its constant is requested:
        //   aload 6 ; getstatic FileFormat.<C> ; if_acmpne SKIP ;
        //   <verbatim block> ; SKIP:
        // Enum identity comparison `ff == FileFormat.<CONST>` (GETSTATIC +
        // IF_ACMPNE), the natural idiom: the TeaVM codegen bug on this shape
        // under lazy classinit (once worked around by
        // PatchCluster/isStateByName) is fixed at the source by the teavm
        // patch's Fix B. Output unchanged.
        Map<LabelNode, LabelNode> cloneMap = new HashMap<>();
        for (int i = 1; i <= 18; i++) {
            String cName = caseConst[i];
            if (!keepConsts.contains(cName)) continue;
            LabelNode srcLabel = constToLabel.get(cName);
            List<AbstractInsnNode> block = blocks.get(srcLabel);
            if (block == null || block.isEmpty())
                throw new RuntimeException("PatchFormatKeep: empty branch block for " + cName);
            LabelNode skip = new LabelNode();
            body.add(new VarInsnNode(Opcodes.ALOAD, 6));
            body.add(new FieldInsnNode(Opcodes.GETSTATIC, FF, cName, "L" + FF + ";"));
            body.add(new JumpInsnNode(Opcodes.IF_ACMPNE, skip));
            // Verbatim copy of the block (blocks have no internal jump nor
            // internal target label => clone needs no remap, but a cloneMap is
            // passed for safety).
            for (AbstractInsnNode in : block) {
                if (in instanceof LabelNode) continue; // the case label itself
                body.add(in.clone(cloneMap));
            }
            body.add(skip);
        }
        // End: throw new UnsupportedOperationException(ff.toString())
        body.add(new TypeInsnNode(Opcodes.NEW, "java/lang/UnsupportedOperationException"));
        body.add(new InsnNode(Opcodes.DUP));
        body.add(new VarInsnNode(Opcodes.ALOAD, 6));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, FF, "toString",
                "()Ljava/lang/String;", false));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,
                "java/lang/UnsupportedOperationException", "<init>",
                "(Ljava/lang/String;)V", false));
        body.add(new InsnNode(Opcodes.ATHROW));

        mn.instructions.clear();
        mn.tryCatchBlocks.clear();
        if (mn.localVariables != null) mn.localVariables.clear();
        mn.instructions.add(body);
        mn.maxStack = 8;
        mn.maxLocals = 8;
    }

    // Slices the branch block: from the label (excluded from the copy) to
    // the 1st ARETURN/ATHROW inclusive. Includes the intermediate
    // instructions (new/dup/getfield/invoke...). Skips stray
    // LabelNode/LineNumberNode/FrameNode.
    private static List<AbstractInsnNode> sliceBranch(InsnList insns, LabelNode start) {
        List<AbstractInsnNode> out = new ArrayList<>();
        AbstractInsnNode cur = start;
        boolean seenStart = false;
        while (cur != null) {
            if (cur == start) { seenStart = true; cur = cur.getNext(); continue; }
            int t = cur.getType();
            if (t == AbstractInsnNode.LINE || t == AbstractInsnNode.FRAME) {
                cur = cur.getNext(); continue;
            }
            out.add(cur);
            int op = cur.getOpcode();
            if (op == Opcodes.ARETURN || op == Opcodes.ATHROW) break;
            cur = cur.getNext();
        }
        if (!seenStart || out.isEmpty())
            throw new RuntimeException("PatchFormatKeep: branch block not found");
        return out;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
