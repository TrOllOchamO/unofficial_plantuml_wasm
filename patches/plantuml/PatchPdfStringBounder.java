// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (pdf-stringbounder).
//
// feature.format.pdf axis. Same problem as braille/tikz:
// FileFormat.getDefaultStringBounder(TikzFontDistortion, SvgCharSizeHack)
// starts with `if (TeaVM.isTeaVM()) return new StringBounderTeaVM();`
// applying to ALL formats. Under TeaVM the PDF layout would therefore use
// StringBounderTeaVM (sfntly/FreeType metrics on DejaVu) instead of
// StringBounderOpenPdf (Type1/AFM widths via OpenPDF BaseFont), which the
// CLI uses for PDF -> divergent MediaBox/BBox/positions.
//
// We insert at the head of getDefaultStringBounder, BEFORE the isTeaVM
// short-circuit, an early return for the PDF format:
//   if (this == FileFormat.PDF) return new StringBounderOpenPdf();
// Enum identity (GETSTATIC + IF_ACMPNE), the natural idiom: the TeaVM
// codegen bug on enum comparisons under lazy classinit is fixed at the
// source by the teavm patch's Fix B. StringBounderOpenPdf measures via
// BaseFont.createFont(Times-Roman)+getWidthPoint on the embedded AFM
// (PatchPdfAfm) -> byte-identical to the CLI by construction.
//
// feature.format.pdf gate (StripPlantumlDriver.java). OFF => jar unchanged.
// Loud failure if the site does not exist (upstream changed).
//
// Usage: java PatchPdfStringBounder <in.jar> <out.jar>   (in may == out)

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
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchPdfStringBounder {

    private static final String TARGET = "net/sourceforge/plantuml/FileFormat.class";
    private static final String FF = "net/sourceforge/plantuml/FileFormat";
    private static final String SB = "net/sourceforge/plantuml/klimt/font/StringBounder";
    private static final String SB_PDF = "net/sourceforge/plantuml/openpdf/StringBounderOpenPdf";
    private static final String GET_DEFAULT = "getDefaultStringBounder";
    private static final String GET_DEFAULT_DESC =
            "(Lnet/sourceforge/plantuml/TikzFontDistortion;Lnet/sourceforge/plantuml/text/SvgCharSizeHack;)L" + SB + ";";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchPdfStringBounder <in.jar> <out.jar>");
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
            throw new IOException("PatchPdfStringBounder: " + TARGET + " not found in jar");
        System.out.println("PatchPdfStringBounder: PDF format routed to StringBounderOpenPdf");
    }

    private static byte[] patch(byte[] classBytes, boolean[] found) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        found[0] = true;
        boolean patched = false;
        for (MethodNode mn : cn.methods) {
            if (GET_DEFAULT.equals(mn.name) && GET_DEFAULT_DESC.equals(mn.desc)) {
                prependPdfCheck(mn);
                patched = true;
            }
        }
        if (!patched)
            throw new RuntimeException("PatchPdfStringBounder: " + GET_DEFAULT + GET_DEFAULT_DESC + " introuvable");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static void prependPdfCheck(MethodNode mn) {
        InsnList pre = new InsnList();
        LabelNode skip = new LabelNode();
        pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                            // this
        pre.add(new FieldInsnNode(Opcodes.GETSTATIC, FF, "PDF", "L" + FF + ";"));
        pre.add(new JumpInsnNode(Opcodes.IF_ACMPNE, skip));                    // this != FileFormat.PDF -> skip
        pre.add(new TypeInsnNode(Opcodes.NEW, SB_PDF));
        pre.add(new InsnNode(Opcodes.DUP));
        pre.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, SB_PDF, "<init>", "()V", false));
        pre.add(new InsnNode(Opcodes.ARETURN));                               // return new StringBounderOpenPdf()
        pre.add(skip);
        mn.instructions.insert(pre);
        if (mn.maxStack < 2) mn.maxStack = 2;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
