// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
//
// Empties the body of targeted methods (replaced by a bare `return`) to cut
// reachability subtrees useless under TeaVM-WASI.
//
// v1 targets:
//   - net.sourceforge.plantuml.stats.StatsUtilsIncrement.onceMoreParse(JLjava/lang/Class;)V
//     Statistics (files/Preferences/Logger/shutdown-hook/ReentrantLock) -
//     meaningless in the pure wasm and reached unconditionally from
//     PSystemBuilder.createPSystem. The no-op removes the whole stats
//     subtree (Runtime.addShutdownHook, Logger.setFilter,
//     java.util.prefs.Preferences, java.util.concurrent.locks.ReentrantLock,
//     PrintWriter...).
//
// Touches ONLY `void` methods (body -> RETURN). Loud failure if a target is
// absent.
//
// Usage: java PatchNoopMethods <in.jar> <out.jar>

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class PatchNoopMethods {

    // class-entry -> list of "name desc" of the void methods to empty.
    private static final Map<String, java.util.List<String>> TARGETS = new HashMap<>();
    static {
        // Stats: onceMoreParse + the <clinit> whose static initializers pull
        // ReentrantLock / Preferences / Logger.setFilter /
        // Runtime.addShutdownHook. Inert in the wasm.
        TARGETS.put("net/sourceforge/plantuml/stats/StatsUtilsIncrement.class",
                java.util.Arrays.asList("onceMoreParse (JLjava/lang/Class;)V", "<clinit> ()V"));
        TARGETS.put("net/sourceforge/plantuml/stats/StatsUtils.class",
                java.util.Arrays.asList("<clinit> ()V"));
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchNoopMethods <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        Map<String, Boolean> done = new HashMap<>();
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);

        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGETS.containsKey(e.getName())) {
                    data = noop(data, TARGETS.get(e.getName()), done, e.getName());
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());

        for (String k : TARGETS.keySet()) {
            if (!Boolean.TRUE.equals(done.get(k)))
                throw new IOException("PatchNoopMethods: target not patched: " + k + " " + TARGETS.get(k));
        }
    }

    private static byte[] noop(byte[] classBytes, java.util.List<String> nameDescs, Map<String, Boolean> done, String entry) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        int patchedCount = 0;
        for (String nameDesc : nameDescs) {
            String[] nd = nameDesc.split(" ", 2);
            String name = nd[0], desc = nd[1];
            for (MethodNode mn : cn.methods) {
                if (name.equals(mn.name) && desc.equals(mn.desc)) {
                    if (!desc.endsWith(")V"))
                        throw new RuntimeException("PatchNoopMethods: not void: " + entry + " " + nameDesc);
                    mn.instructions.clear();
                    mn.tryCatchBlocks.clear();
                    if (mn.localVariables != null) mn.localVariables.clear();
                    mn.instructions.add(new InsnNode(Opcodes.RETURN));
                    mn.maxStack = 0;
                    patchedCount++;
                }
            }
        }
        if (patchedCount == nameDescs.size()) {
            done.put(entry, Boolean.TRUE);
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
                @Override protected String getCommonSuperClass(String a, String b) {
                    try { return super.getCommonSuperClass(a, b); }
                    catch (Throwable t) { return "java/lang/Object"; }
                }
            };
            cn.accept(cw);
            System.out.println("PatchNoopMethods: emptied " + patchedCount + " method(s) in " + entry);
            return cw.toByteArray();
        }
        return classBytes;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
