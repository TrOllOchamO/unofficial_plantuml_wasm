// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
//
// feature.format.latex axis (FileFormat.LATEX / LATEX_DETERMINISTIC /
// LATEX_NO_PREAMBLE, TikZ output). Same problem as
// PatchBrailleStringBounder:
// FileFormat.getDefaultStringBounder(TikzFontDistortion, SvgCharSizeHack)
// starts with a short-circuit `if (TeaVM.isTeaVM()) return new
// StringBounderTeaVM();` applying to ALL formats. Under TeaVM the TikZ
// layout would therefore use StringBounderTeaVM (sfntly/FreeType metrics)
// instead of StringBounderTikz (xelatex measurement via our
// TikzMetrics/HbBridge overlay) -> measurements divergent from the CLI.
//
// We insert at the head of getDefaultStringBounder, BEFORE the isTeaVM
// short-circuit, an early return for the LaTeX formats:
//   if (this in {LATEX, LATEX_DETERMINISTIC, LATEX_NO_PREAMBLE})
//       return new StringBounderTikz(tikzFontDistortion, this);
// Enum identity (GETSTATIC + IF_ACMPEQ), the natural idiom: the TeaVM
// codegen bug on enum comparisons under lazy classinit is fixed at the
// source by the teavm patch's Fix B. The other formats fall back intact on
// the short-circuit -> StringBounderTeaVM.
//
// feature.format.latex gate (StripPlantumlDriver.java). OFF => jar
// unchanged. Loud failure if the site does not exist (upstream changed).
//
// Usage: java PatchTikzStringBounder <in.jar> <out.jar>   (in may == out)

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
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchTikzStringBounder {

    private static final String TARGET = "net/sourceforge/plantuml/FileFormat.class";
    private static final String FF = "net/sourceforge/plantuml/FileFormat";
    private static final String SB = "net/sourceforge/plantuml/klimt/font/StringBounder";
    private static final String SB_TIKZ = "net/sourceforge/plantuml/StringBounderTikz";
    private static final String GET_DEFAULT = "getDefaultStringBounder";
    private static final String GET_DEFAULT_DESC =
            "(Lnet/sourceforge/plantuml/TikzFontDistortion;Lnet/sourceforge/plantuml/text/SvgCharSizeHack;)L" + SB + ";";
    private static final String TIKZ_CTOR_DESC =
            "(Lnet/sourceforge/plantuml/TikzFontDistortion;Lnet/sourceforge/plantuml/FileFormat;)V";
    private static final String[] LATEX_NAMES = {"LATEX", "LATEX_DETERMINISTIC", "LATEX_NO_PREAMBLE"};

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchTikzStringBounder <in.jar> <out.jar>");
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
            throw new IOException("PatchTikzStringBounder: " + TARGET + " not found in jar");
        System.out.println("PatchTikzStringBounder: LATEX formats routed to StringBounderTikz");
    }

    private static byte[] patch(byte[] classBytes, boolean[] found) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        found[0] = true;

        boolean patched = false;
        for (MethodNode mn : cn.methods) {
            if (GET_DEFAULT.equals(mn.name) && GET_DEFAULT_DESC.equals(mn.desc)) {
                prependLatexCheck(mn);
                patched = true;
            }
        }
        if (!patched)
            throw new RuntimeException("PatchTikzStringBounder: " + GET_DEFAULT + GET_DEFAULT_DESC + " introuvable");

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static void prependLatexCheck(MethodNode mn) {
        InsnList pre = new InsnList();
        LabelNode doTikz = new LabelNode();
        LabelNode skip = new LabelNode();
        for (String name : LATEX_NAMES) {
            pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                            // this
            pre.add(new FieldInsnNode(Opcodes.GETSTATIC, FF, name, "L" + FF + ";"));
            pre.add(new JumpInsnNode(Opcodes.IF_ACMPEQ, doTikz));                  // this == FileFormat.<name> -> doTikz
        }
        pre.add(new JumpInsnNode(Opcodes.GOTO, skip));
        pre.add(doTikz);
        pre.add(new TypeInsnNode(Opcodes.NEW, SB_TIKZ));
        pre.add(new InsnNode(Opcodes.DUP));
        pre.add(new VarInsnNode(Opcodes.ALOAD, 1));                               // TikzFontDistortion
        pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                               // this (FileFormat)
        pre.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, SB_TIKZ, "<init>", TIKZ_CTOR_DESC, false));
        pre.add(new InsnNode(Opcodes.ARETURN));                                   // return new StringBounderTikz(fd, this)
        pre.add(skip);
        mn.instructions.insert(pre);
        if (mn.maxStack < 4) mn.maxStack = 4;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
