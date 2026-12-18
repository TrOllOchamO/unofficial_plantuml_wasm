// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (pdf-pixel-driver).
//
// feature.format.pdf axis. UGraphicPdf.register() (upstream) registers NO
// driver for UPixel -> any pixel art (salt <<...>>) throws
// UnsupportedOperationException (AbstractUGraphic.draw) and yields a CRASH
// REPORT instead of the render. We insert at the head of register():
//     registerDriver(UPixel.class, new org.plantumlwasm.pdf.DriverPixelPdf(this));
// (DriverPixelPdf = our home driver, modeled on DriverPixelSvg). Applied on
// BOTH SIDES (wasm jar in-place + cli-overlay via GenRefs) => byte-identical.
//
// feature.format.pdf gate (StripPlantumlDriver). Loud failure if the site changed.
//
// Usage: java PatchPdfPixelDriver <in.jar> <out.jar>            (in may == out)
//    or: java PatchPdfPixelDriver --overlay <jar> <overlayDir>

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
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchPdfPixelDriver {

    private static final String TARGET = "net/sourceforge/plantuml/openpdf/UGraphicPdf.class";
    private static final String ABSTRACT = "net/sourceforge/plantuml/klimt/drawing/AbstractUGraphic";
    private static final String UPIXEL = "net/sourceforge/plantuml/klimt/shape/UPixel";
    private static final String DRIVER = "org/plantumlwasm/pdf/DriverPixelPdf";
    private static final String CLIPC = "net/sourceforge/plantuml/klimt/ClipContainer";
    private static final String UDRIVER = "net/sourceforge/plantuml/klimt/drawing/UDriver";

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && "--overlay".equals(args[0])) {
            overlay(Paths.get(args[1]), Paths.get(args[2]));
            return;
        }
        if (args.length != 2) {
            System.err.println("usage: PatchPdfPixelDriver <in.jar> <out.jar>");
            System.err.println("   or: PatchPdfPixelDriver --overlay <jar> <overlayDir>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean[] found = {false};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, found);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (!found[0]) throw new IOException("PatchPdfPixelDriver: " + TARGET + " not found");
        System.out.println("PatchPdfPixelDriver: registered UPixel -> DriverPixelPdf");
    }

    private static void overlay(Path jar, Path overlayDir) throws IOException {
        Files.createDirectories(overlayDir);
        Path existing = overlayDir.resolve(TARGET);
        byte[] data;
        if (Files.exists(existing)) {
            data = Files.readAllBytes(existing);          // compose on prior overlay
        } else {
            try (ZipFile zf = new ZipFile(jar.toFile())) {
                ZipEntry e = zf.getEntry(TARGET);
                if (e == null) throw new IOException("PatchPdfPixelDriver: missing " + TARGET + " in " + jar);
                try (InputStream is = zf.getInputStream(e)) { data = readAll(is); }
            }
        }
        boolean[] found = {false};
        data = patch(data, found);
        if (!found[0]) throw new IOException("PatchPdfPixelDriver --overlay: register() not found");
        if (existing.getParent() != null) Files.createDirectories(existing.getParent());
        Files.write(existing, data);
        System.out.println("PatchPdfPixelDriver --overlay: registered UPixel -> DriverPixelPdf -> " + overlayDir);
    }

    private static byte[] patch(byte[] cb, boolean[] found) {
        ClassReader cr = new ClassReader(cb);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        boolean patched = false;
        for (MethodNode mn : cn.methods) {
            if ("register".equals(mn.name) && "()V".equals(mn.desc)) {
                InsnList pre = new InsnList();
                pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                          // this (receiver)
                pre.add(new LdcInsnNode(Type.getObjectType(UPIXEL)));                // UPixel.class
                pre.add(new TypeInsnNode(Opcodes.NEW, DRIVER));
                pre.add(new InsnNode(Opcodes.DUP));
                pre.add(new VarInsnNode(Opcodes.ALOAD, 0));                          // this as ClipContainer
                pre.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, DRIVER, "<init>", "(L" + CLIPC + ";)V", false));
                pre.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ABSTRACT, "registerDriver",
                        "(Ljava/lang/Class;L" + UDRIVER + ";)V", false));
                mn.instructions.insert(pre);
                if (mn.maxStack < 5) mn.maxStack = 5;
                patched = true;
            }
        }
        found[0] = true;
        if (!patched) throw new RuntimeException("PatchPdfPixelDriver: register()V introuvable");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS) {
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
