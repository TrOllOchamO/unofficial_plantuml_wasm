// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (vdx-dumpstack-strip).
//
// net.sourceforge.plantuml.klimt.drawing.visio.DriverTextVdx.draw(...) starts
// with a `java.lang.Thread.dumpStack()` call (upstream debug leftover, writes
// a trace to stderr and has NO effect on the VDX output). The TeaVM-WASI
// 0.13.x classlib does not implement Thread.dumpStack => the LINK fails
// ("Method java.lang.Thread.dumpStack()V was not found") as soon as the VDX
// driver is kept. We REMOVE the `invokestatic Thread.dumpStack` instruction
// (a static INVOKE with no argument nor result: isolated removal, stack
// unchanged). The VDX output stays byte-identical to the CLI (dumpStack only
// writes to stderr).
//
// Loud failure if the call is absent (upstream cleaned up the debug).
//
// Usage: java PatchVdxDumpStack <in.jar> <out.jar>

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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class PatchVdxDumpStack {

    private static final String TARGET = "net/sourceforge/plantuml/klimt/drawing/visio/DriverTextVdx.class";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchVdxDumpStack <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] removed = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, removed);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (removed[0] == 0)
            throw new IOException("PatchVdxDumpStack: no Thread.dumpStack() call found in DriverTextVdx "
                    + "- upstream changed?");
        System.out.println("PatchVdxDumpStack: removed " + removed[0]
                + " Thread.dumpStack() call(s) from DriverTextVdx");
    }

    private static byte[] patch(byte[] classBytes, int[] removed) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode m = (MethodInsnNode) in;
                    if (m.getOpcode() == Opcodes.INVOKESTATIC
                            && "java/lang/Thread".equals(m.owner)
                            && "dumpStack".equals(m.name)
                            && "()V".equals(m.desc)) {
                        mn.instructions.remove(in);
                        removed[0]++;
                    }
                }
            }
        }
        ClassWriter cw = new ClassWriter(0);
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
