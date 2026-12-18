// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (png-managepattern-noop).
//
// Gated feature.format.png: neutralizes the -tpng raster-pipeline methods
// that prevent the TeaVM-WASI LINK, without touching the
// classlib.
//
// Target: net.sourceforge.plantuml.klimt.drawing.g2d.DriverRectangleG2d
//         .managePattern(UParam, Graphics2D)V
//   This method builds a TexturePaint from a BufferedImage filled pixel by
//   pixel via BufferedImage.setRGB(int,int,int) - a method ABSENT from the
//   TeaVM-WASI classlib's TBufferedImage stub (the link fails:
//   "Method java.awt.image.BufferedImage.setRGB(III)V was not found").
//   Background patterns/hatchings are a rare case; we no-op
//   the method (body -> RETURN): the rectangle keeps its current paint
//   (solid background instead of the pattern). Documented degradation; to
//   close when TBufferedImage exposes setRGB/getType (or via a home raster
//   BufferedImage).
//
// `void` method => body replaced by a plain RETURN. Loud failure if the
// target is missing (upstream changed).
//
// Usage: java PatchPngStubs <in.jar> <out.jar>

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
import org.objectweb.asm.tree.MethodNode;

public final class PatchPngStubs {

    private static final String TARGET =
            "net/sourceforge/plantuml/klimt/drawing/g2d/DriverRectangleG2d.class";
    private static final String M_NAME = "managePattern";
    private static final String M_DESC =
            "(Lnet/sourceforge/plantuml/klimt/UParam;Ljava/awt/Graphics2D;)V";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchPngStubs <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean[] done = {false};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, done);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (!done[0])
            throw new IOException("PatchPngStubs: " + M_NAME + M_DESC
                    + " not found in DriverRectangleG2d - upstream changed?");
        System.out.println("PatchPngStubs: no-op'd DriverRectangleG2d.managePattern (PNG pattern fill degraded)");
    }

    private static byte[] patch(byte[] classBytes, boolean[] done) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (M_NAME.equals(mn.name) && M_DESC.equals(mn.desc)) {
                InsnList body = new InsnList();
                body.add(new InsnNode(Opcodes.RETURN));
                mn.instructions.clear();
                if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
                if (mn.localVariables != null) mn.localVariables.clear();
                mn.instructions.add(body);
                mn.maxStack = 0;
                mn.maxLocals = 2;
                done[0] = true;
            }
        }
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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
