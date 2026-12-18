// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build). See
// patches/MANIFEST.md (smetana-lock-noop), docs/configurability.md (feature.layout.smetana).
//
// Neutralizes the java.util.concurrent.locks.ReentrantLock of
// net.sourceforge.plantuml.sdot.CucaDiagramFileMakerSmetana, reached ONLY
// when the feature.layout.smetana axis is ON (a cuca diagram with
// `!pragma layout smetana` routes to this maker via exportDiagramInternal).
// The TeaVM-WASI classlib does NOT provide ReentrantLock -> the link fails:
//     Class java.util.concurrent.locks.ReentrantLock was not found
//       at CucaDiagramFileMakerSmetana.<clinit>
//
// The lock is `private static final Lock lock = new ReentrantLock();`, taken
// in createFile() around createFileLocked() (the Smetana engine mutates a
// global state `smetana.core.Globals` -> upstream serializes renders). Under
// WASI the runtime is SINGLE-THREADED: the lock is useless (same reason as
// the gantt-perf-regexcomposed shadow, AtomicReference->plain field). We
// remove it:
//   1. <clinit>: remove the sequence `NEW ReentrantLock / DUP /
//      INVOKESPECIAL <init> / PUTSTATIC lock` -> the `lock` field stays null.
//   2. Every method: remove each pair `GETSTATIC lock ;
//      INVOKEINTERFACE Lock.lock()|unlock()` (zero stack effect:
//      lock()/unlock() consume the ref and return nothing). After removal,
//      `lock` is never dereferenced => ReentrantLock disappears from the
//      reachability graph.
// Rendering semantics unchanged (single-threaded: no contention) =>
// coordinates byte-identical to the CLI. The Smetana C-port codegen bug
// (areturn->athrow) is fixed at the source in the TeaVM patch (emulatedTry
// fix; the old FixSmetanaReturn postprocess surgery was removed).
//
// Applied ONLY if layout.smetana is ON (strip gate). Loud failure if the
// target is missing (the link would fail anyway otherwise).
//
// Usage: java PatchSmetanaLock <in.jar> <out.jar>   (in may == out)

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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

public final class PatchSmetanaLock {

    static final String TARGET = "net/sourceforge/plantuml/sdot/CucaDiagramFileMakerSmetana.class";
    static final String OWNER = "net/sourceforge/plantuml/sdot/CucaDiagramFileMakerSmetana";
    static final String LOCK_FIELD = "lock";
    static final String REENTRANT = "java/util/concurrent/locks/ReentrantLock";
    static final String LOCK_IFACE = "java/util/concurrent/locks/Lock";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchSmetanaLock <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean seen = false;
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);

        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) {
                    seen = true;
                    data = neutralizeLock(data);
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());

        if (!seen) throw new IOException("PatchSmetanaLock: target class not found: " + TARGET);
    }

    private static byte[] neutralizeLock(byte[] classBytes) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        int clinitRemoved = 0;   // NEW/DUP/INVOKESPECIAL/PUTSTATIC removed
        int lockCallsRemoved = 0; // GETSTATIC lock + INVOKEINTERFACE lock/unlock pairs

        for (MethodNode mn : cn.methods) {
            AbstractInsnNode[] arr = mn.instructions.toArray();
            for (int i = 0; i < arr.length; i++) {
                AbstractInsnNode in = arr[i];

                // 1) <clinit>: NEW ReentrantLock / DUP / INVOKESPECIAL <init> / PUTSTATIC lock
                if (in.getOpcode() == Opcodes.NEW && in instanceof TypeInsnNode
                        && REENTRANT.equals(((TypeInsnNode) in).desc)) {
                    AbstractInsnNode dup = arr[i + 1];
                    AbstractInsnNode init = arr[i + 2];
                    AbstractInsnNode put = arr[i + 3];
                    if (dup.getOpcode() == Opcodes.DUP
                            && init.getOpcode() == Opcodes.INVOKESPECIAL
                            && put.getOpcode() == Opcodes.PUTSTATIC
                            && put instanceof FieldInsnNode
                            && LOCK_FIELD.equals(((FieldInsnNode) put).name)
                            && OWNER.equals(((FieldInsnNode) put).owner)) {
                        mn.instructions.remove(in);
                        mn.instructions.remove(dup);
                        mn.instructions.remove(init);
                        mn.instructions.remove(put);
                        clinitRemoved++;
                        continue;
                    }
                }

                // 2) GETSTATIC lock ; INVOKEINTERFACE Lock.lock()/unlock()
                if (in.getOpcode() == Opcodes.GETSTATIC && in instanceof FieldInsnNode
                        && LOCK_FIELD.equals(((FieldInsnNode) in).name)
                        && OWNER.equals(((FieldInsnNode) in).owner)) {
                    AbstractInsnNode call = arr[i + 1];
                    if (call.getOpcode() == Opcodes.INVOKEINTERFACE
                            && call instanceof MethodInsnNode
                            && LOCK_IFACE.equals(((MethodInsnNode) call).owner)
                            && (((MethodInsnNode) call).name.equals("lock")
                                || ((MethodInsnNode) call).name.equals("unlock"))) {
                        mn.instructions.remove(in);
                        mn.instructions.remove(call);
                        lockCallsRemoved++;
                    }
                }
            }
        }

        if (clinitRemoved != 1)
            throw new RuntimeException("PatchSmetanaLock: expected 1 ReentrantLock init in <clinit>, found "
                    + clinitRemoved + " - upstream changed?");
        if (lockCallsRemoved < 2)
            throw new RuntimeException("PatchSmetanaLock: expected >=2 lock/unlock calls, found "
                    + lockCallsRemoved + " - upstream changed?");

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        System.out.println("PatchSmetanaLock: neutralized ReentrantLock (clinit init removed, "
                + lockCallsRemoved + " lock/unlock calls removed)");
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
