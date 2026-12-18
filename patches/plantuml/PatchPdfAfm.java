// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (pdf-afm-resources).
//
// feature.format.pdf gate: under TeaVM-WASI, Class.getResourceAsStream is a
// no-op, so org.openpdf.text.pdf.BaseFont.getResourceStream returns null and
// loading the standard-14 fonts throws "Cannot load font Times-Roman". We
// insert at the HEAD of each getResourceStream overload an early return:
//
//   InputStream s = PdfResources.getResourceStream(name);
//   if (s != null) return s;
//
// PdfResources serves the 14 embedded AFM (AfmData, gen AfmDataGenerator,
// same bytes as the jar => same Type1 widths). name (arg0) is the full
// resource path (org/openpdf/text/pdf/fonts/X.afm). If the AFM is unknown
// (other resource), s==null and the original body executes (null under
// WASI).
//
// Loud failure if BaseFont or getResourceStream is absent (upstream changed).
//
// Usage: java PatchPdfAfm <in.jar> <out.jar>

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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchPdfAfm {

    private static final String TARGET = "org/openpdf/text/pdf/BaseFont.class";
    private static final String METHOD = "getResourceStream";
    private static final String PDFRES = "org/plantumlwasm/runtime/PdfResources";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchPdfAfm <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] patched = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, patched);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (patched[0] == 0)
            throw new IOException("PatchPdfAfm: " + METHOD + " not found in BaseFont - upstream changed?");
        System.out.println("PatchPdfAfm: routed " + patched[0]
                + " getResourceStream overload(s) to embedded AFM (PdfResources)");
    }

    private static byte[] patch(byte[] classBytes, int[] patched) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (!METHOD.equals(mn.name)) continue;
            // arg0 must be String; return type InputStream.
            if (!mn.desc.startsWith("(Ljava/lang/String;")) continue;
            if (!mn.desc.endsWith(")Ljava/io/InputStream;")) continue;
            InsnList pre = new InsnList();
            LabelNode skip = new LabelNode();
            pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                       // name
            pre.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PDFRES,
                    "getResourceStream", "(Ljava/lang/String;)Ljava/io/InputStream;", false));
            pre.add(new InsnNode(Opcodes.DUP));
            pre.add(new JumpInsnNode(Opcodes.IFNULL, skip));                  // null -> original body
            pre.add(new InsnNode(Opcodes.ARETURN));                           // else return the stream
            pre.add(skip);
            pre.add(new InsnNode(Opcodes.POP));                              // drop the null dup
            mn.instructions.insert(pre);
            if (mn.maxStack < 2) mn.maxStack = 2;
            patched[0]++;
        }
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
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
