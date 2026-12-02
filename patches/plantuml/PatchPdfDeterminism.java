// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (pdf-determinism-pin).
//
// feature.format.pdf gate. Pins the 3 NON-DETERMINISTIC fields of the
// OpenPDF PDF, on BOTH SIDES (in-place on the wasm jar + overlay on the
// reference CLI via GenRefs, same procedure as random-pin / clock):
//
//   1. org.openpdf.text.Document.getVersionNumber() -> "3.0.5"
//      (read from a manifest via getResourceAsStream, null under WASI =>
//       "UNKNOWN"; the CLI reads "3.0.5". Producer = "OpenPDF <version>".)
//   2. org.openpdf.text.pdf.PdfEncryption.createDocumentId() -> fixed byte[16]
//      (otherwise MD5(time+memory), random per run on BOTH sides => /ID).
//   3. org.openpdf.text.pdf.PdfDate.<init>() -> FIXED date 2002-02-08T00:00:00
//      (otherwise new GregorianCalendar()=now on the CLI, epoch 0 under
//       WASI => /CreationDate).
//
// Identical values on both sides => byte-identical. Loud failure if a site
// is absent (upstream changed).
//
// Two modes (the pin acts on BOTH sides of the byte-identity contract):
//   <in.jar> <out.jar>          : in-place on the wasm jar (StripPlantumlDriver).
//   --overlay <jar> <overlayDir>: emits ONLY the 3 pinned .class into
//                                 cli-overlay (prepended to the CLI
//                                 classpath by tests/GenRefs.java).
//                                 COMPOSES with earlier overlays: each
//                                 target class is re-read from overlayDir if
//                                 a previous patcher (PatchRandomCalls)
//                                 already wrote it there, else from the jar.

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchPdfDeterminism {

    private static final String DOCUMENT = "org/openpdf/text/Document.class";
    private static final String PDFENC = "org/openpdf/text/pdf/PdfEncryption.class";
    private static final String PDFDATE = "org/openpdf/text/pdf/PdfDate.class";
    private static final String GCAL = "java/util/GregorianCalendar";
    private static final String PDFDATE_I = "org/openpdf/text/pdf/PdfDate";

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && "--overlay".equals(args[0])) {
            overlay(Paths.get(args[1]), Paths.get(args[2]));
            return;
        }
        if (args.length != 2) {
            System.err.println("usage: PatchPdfDeterminism <in.jar> <out.jar>");
            System.err.println("   or: PatchPdfDeterminism --overlay <jar> <overlayDir>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] done = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                data = patchOne(e.getName(), data, done);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (done[0] != 3)
            throw new IOException("PatchPdfDeterminism: expected 3 pins, applied " + done[0] + " (upstream changed?)");
        System.out.println("PatchPdfDeterminism: pinned version + documentId + creationDate");
    }

    private static byte[] patchOne(String name, byte[] data, int[] done) {
        if (DOCUMENT.equals(name)) return patchDocument(data, done);
        if (PDFENC.equals(name)) return patchEncryption(data, done);
        if (PDFDATE.equals(name)) return patchDate(data, done);
        return data;
    }

    /** Emit the 3 pinned classes into overlayDir, COMPOSING with any earlier
     *  overlay (read the class from overlayDir if present, else from the jar). */
    private static void overlay(Path jar, Path overlayDir) throws IOException {
        Files.createDirectories(overlayDir);
        int[] done = {0};
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            for (String name : new String[]{DOCUMENT, PDFENC, PDFDATE}) {
                Path existing = overlayDir.resolve(name);
                byte[] data;
                if (Files.exists(existing)) {
                    data = Files.readAllBytes(existing);       // compose on prior overlay
                } else {
                    ZipEntry e = zf.getEntry(name);
                    if (e == null) throw new IOException("PatchPdfDeterminism: missing " + name + " in " + jar);
                    try (InputStream is = zf.getInputStream(e)) { data = readAll(is); }
                }
                data = patchOne(name, data, done);
                if (existing.getParent() != null) Files.createDirectories(existing.getParent());
                Files.write(existing, data);
            }
        }
        if (done[0] != 3)
            throw new IOException("PatchPdfDeterminism --overlay: expected 3 pins, applied " + done[0] + " (upstream changed?)");
        System.out.println("PatchPdfDeterminism --overlay: pinned version + documentId + creationDate -> " + overlayDir);
    }

    private static byte[] patchDocument(byte[] cb, int[] done) {
        return transform(cb, cn -> {
            for (MethodNode mn : cn.methods) {
                if (mn.name.equals("getVersionNumber") && mn.desc.equals("()Ljava/lang/String;")) {
                    InsnList b = new InsnList();
                    b.add(new LdcInsnNode("3.0.5"));
                    b.add(new InsnNode(Opcodes.ARETURN));
                    replace(mn, b, 1);
                    done[0]++;
                }
            }
        });
    }

    private static byte[] patchEncryption(byte[] cb, int[] done) {
        return transform(cb, cn -> {
            for (MethodNode mn : cn.methods) {
                // createDocumentId() = SECURE_RANDOM.nextBytes(new byte[16]); the /ID
                // hex-wraps it. SecureRandom is non-deterministic per run on the CLI
                // and yields a different stream under TeaVM-WASI, so pin it to a fixed
                // 16-zero id on BOTH sides => identical /ID.
                if (mn.name.equals("createDocumentId") && mn.desc.equals("()[B")) {
                    InsnList b = new InsnList();
                    b.add(new IntInsnNode(Opcodes.BIPUSH, 16));
                    b.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_BYTE));  // new byte[16] (zeros)
                    b.add(new InsnNode(Opcodes.ARETURN));
                    replace(mn, b, 1);
                    done[0]++;
                }
            }
        });
    }

    private static byte[] patchDate(byte[] cb, int[] done) {
        return transform(cb, cn -> {
            for (MethodNode mn : cn.methods) {
                if (mn.name.equals("<init>") && mn.desc.equals("()V")) {
                    // this(new GregorianCalendar(2002, 1, 8, 0, 0, 0))  // 2002-02-08 (month 0-based)
                    InsnList b = new InsnList();
                    b.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    b.add(new TypeInsnNode(Opcodes.NEW, GCAL));
                    b.add(new InsnNode(Opcodes.DUP));
                    b.add(new IntInsnNode(Opcodes.SIPUSH, 2002));
                    b.add(new InsnNode(Opcodes.ICONST_1));
                    b.add(new IntInsnNode(Opcodes.BIPUSH, 8));
                    b.add(new InsnNode(Opcodes.ICONST_0));
                    b.add(new InsnNode(Opcodes.ICONST_0));
                    b.add(new InsnNode(Opcodes.ICONST_0));
                    b.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, GCAL, "<init>", "(IIIIII)V", false));
                    b.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, PDFDATE_I, "<init>",
                            "(Ljava/util/Calendar;)V", false));
                    b.add(new InsnNode(Opcodes.RETURN));
                    replace(mn, b, 8);
                    done[0]++;
                }
            }
        });
    }

    // ---- helpers ----
    private interface Tr { void accept(ClassNode cn); }

    private static byte[] transform(byte[] cb, Tr tr) {
        ClassReader cr = new ClassReader(cb);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        tr.accept(cn);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static void replace(MethodNode mn, InsnList body, int maxStack) {
        mn.instructions.clear();
        if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
        if (mn.localVariables != null) mn.localVariables.clear();
        mn.instructions.add(body);
        mn.maxStack = maxStack;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
