// PROVENANCE: home-grown glue (ASM pass, PatchVdxDumpStack model). Category: GLUE (build).
// Traced in patches/MANIFEST.md (webp-systemexit-pop).
//
// net.sourceforge.plantuml.webp.MacroBlock.predictY/predictUV (and
// SubBlock.predict) end the `default:` of their prediction-mode switch with
// `System.out.println("TODO ...")` then `System.exit(0)` - a bitstream error
// branch NEVER reached on a valid VP8 payload (our dedication images are
// fixed and valid; on the CLI this path would KILL the process). The
// TeaVM-WASI classlib does not implement System.exit => the LINK fails as
// soon as the webp decoder is reachable (dedication). We replace
// `invokestatic System.exit(I)V` with POP (the int argument is popped, the
// flow continues to the end of the void method, prediction skipped on an
// unknown mode = same absence of useful effect).
//
// Loud failure if no site (upstream cleaned up).
//
// Usage: java PatchWebpSystemExit <in.jar> <out.jar>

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
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class PatchWebpSystemExit {

    private static final String PREFIX = "net/sourceforge/plantuml/webp/";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchWebpSystemExit <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] swapped = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (e.getName().startsWith(PREFIX) && e.getName().endsWith(".class")) data = patch(data, swapped);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (swapped[0] == 0)
            throw new IOException("PatchWebpSystemExit: no System.exit(I) call found in webp/* "
                    + "- upstream changed?");
        System.out.println("PatchWebpSystemExit: " + swapped[0]
                + " System.exit(I) call(s) -> POP in webp/*");
    }

    private static byte[] patch(byte[] classBytes, int[] swapped) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode m = (MethodInsnNode) in;
                    if (m.getOpcode() == Opcodes.INVOKESTATIC
                            && "java/lang/System".equals(m.owner)
                            && "exit".equals(m.name)
                            && "(I)V".equals(m.desc)) {
                        mn.instructions.set(in, new InsnNode(Opcodes.POP));
                        swapped[0]++;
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
