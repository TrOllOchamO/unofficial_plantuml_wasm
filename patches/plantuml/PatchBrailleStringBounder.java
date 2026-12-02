// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
//
// feature.format.braille axis (FileFormat.BRAILLE_PNG). Surgical fixes in
// net.sourceforge.plantuml.FileFormat, gated on braille.
//
// PROBLEM. Braille rendering (`--tbraille`) rasterizes the diagram into a
// braille-dot grid then encodes it as truecolor PNG. The grid SIZE (hence
// the PNG's) derives from the layout, which MEASURES text through the
// format's StringBounder. For BRAILLE_PNG the CLI uses a bounder whose
// dimension counts braille CELLS (width = 3 *
// BrailleCharFactory.build(s).size() * 4 + 1, height = 20, descent = 4) -
// PURELY in character counts, WITHOUT font metrics.
//
// BUT `FileFormat.getDefaultStringBounder(TikzFontDistortion, SvgCharSizeHack)`
// starts with a short-circuit `if (TeaVM.isTeaVM()) return new
// StringBounderTeaVM();` applying to ALL formats. Under TeaVM the braille
// layout therefore uses StringBounderTeaVM (real sfntly/FreeType metrics)
// instead of cell counting -> different text widths -> shifted layout ->
// DIVERGENT grid (hence PNG) dimensions (measured: ours 934x466 vs ref
// 1051x520 on seq-001, systematically smaller). We canNOT neutralize this
// short-circuit globally (SVG/PNG depend on StringBounderTeaVM).
//
// FIX - getDefaultStringBounder. We insert at the VERY START of the method,
// BEFORE the isTeaVM() short-circuit, a braille-specific test:
//     if (this == FileFormat.BRAILLE_PNG) return <the braille bounder>;
// So BRAILLE_PNG takes the right bounder (cell counting); every other
// format falls back intact on the isTeaVM()->StringBounderTeaVM
// short-circuit.
//
// (Historical FIX 2, OBSOLETE on 1.2026.6: the old anonymous FileFormat$4
// built with `FileFormat.gg.getFontRenderContext()` needed the
// `getstatic gg ; invokevirtual getFontRenderContext` subtree replaced by
// `aconst_null` because gg is NULL under TeaVM; the modern
// StringBounderBraille class has no such FRC dependency.)
//
// Gated feature.format.braille (StripPlantumlDriver.java). OFF => jar
// unchanged. Loud failure if the retouch does not have exactly 1 site
// (upstream changed -> review the mapping).
//
// Usage: java PatchBrailleStringBounder <in.jar> <out.jar>   (in may == out)

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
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
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchBrailleStringBounder {

    private static final String TARGET = "net/sourceforge/plantuml/FileFormat.class";
    private static final String FF = "net/sourceforge/plantuml/FileFormat";
    private static final String SB = "net/sourceforge/plantuml/klimt/font/StringBounder";
    private static final String GET_DEFAULT = "getDefaultStringBounder";
    private static final String GET_DEFAULT_DESC =
            "(Lnet/sourceforge/plantuml/TikzFontDistortion;Lnet/sourceforge/plantuml/text/SvgCharSizeHack;)L" + SB + ";";
    private static final String GET_BRAILLE = "getBrailleStringBounder";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchBrailleStringBounder <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean[] found = {false};
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, found);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());
        if (!found[0])
            throw new IOException("PatchBrailleStringBounder: " + TARGET + " not found in jar");
        System.out.println("PatchBrailleStringBounder: BRAILLE_PNG bounder routed (StringBounderBraille)");
    }

    private static byte[] patch(byte[] classBytes, boolean[] found) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        found[0] = true;

        boolean patchedDefault = false;
        for (MethodNode mn : cn.methods) {
            if (GET_DEFAULT.equals(mn.name) && GET_DEFAULT_DESC.equals(mn.desc)) {
                prependBrailleCheck(mn);
                patchedDefault = true;
            }
        }
        if (!patchedDefault)
            throw new RuntimeException("PatchBrailleStringBounder: " + GET_DEFAULT + GET_DEFAULT_DESC + " not found");

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    // 1.2026.6: the braille bounder is a real StringBounderBraille class (no
    // more anonymous FileFormat$4 nor getBrailleStringBounder, no more
    // gg.getFontRenderContext -> the old FIX 2 is OBSOLETE). We insert at the
    // head of getDefaultStringBounder, BEFORE the isTeaVM short-circuit:
    //   if (this == FileFormat.BRAILLE_PNG) return new StringBounderBraille();
    private static final String SB_BRAILLE = "net/sourceforge/plantuml/StringBounderBraille";

    // Enum identity comparison `this == FileFormat.BRAILLE_PNG` (GETSTATIC +
    // IF_ACMPNE), the natural idiom restored: the TeaVM codegen bug that made
    // this branch silently dead (handler-id dispatch on lazy classinit) is
    // fixed at the source by the teavm patch's Fix B.
    private static void prependBrailleCheck(MethodNode mn) {
        InsnList pre = new InsnList();
        LabelNode skip = new LabelNode();
        pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                                // this
        pre.add(new FieldInsnNode(Opcodes.GETSTATIC, FF, "BRAILLE_PNG", "L" + FF + ";"));
        pre.add(new JumpInsnNode(Opcodes.IF_ACMPNE, skip));                        // this != FileFormat.BRAILLE_PNG -> skip
        pre.add(new TypeInsnNode(Opcodes.NEW, SB_BRAILLE));
        pre.add(new InsnNode(Opcodes.DUP));
        pre.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, SB_BRAILLE, "<init>", "()V", false));
        pre.add(new InsnNode(Opcodes.ARETURN));                                    // return new StringBounderBraille()
        pre.add(skip);
        mn.instructions.insert(pre);
        if (mn.maxStack < 3) mn.maxStack = 3;
    }


    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
