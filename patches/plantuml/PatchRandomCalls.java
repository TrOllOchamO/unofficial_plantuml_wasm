// PROVENANCE: reused from the reference project's PatchRandomCalls
// (SeedSource target renamed org/plantumlwasm/runtime/SeedSource). Category:
// GLUE (build, ASM pass).
//
// Walks every .class of a PlantUML jar and rewrites every bytecode shape:
//     NEW java/util/Random ; DUP ; INVOKESPECIAL Random.<init>()V
// into:
//     INVOKESTATIC org/plantumlwasm/runtime/SeedSource.next()Ljava/util/Random;
// Semantics unchanged for the consumer (a Random lands on the stack) - only
// the seed SOURCE goes from nanoTime-XOR to the deterministic per-render
// rotation (see SeedSource). `new Random(seed)` (single-arg, already
// deterministic) is NOT touched.
//
// Two modes (the pin acts on BOTH sides of the byte-identity contract):
//   --in-place : rewrites a full jar (StripPlantumlDriver -> patched wasm jar).
//   --overlay  : emits ONLY the rewritten .class files into a folder
//                (prepended to the CLI classpath by tests/GenRefs.java - the
//                folder's listing IS the patch surface).
//
// Detection: walk up from each INVOKESPECIAL Random.<init>()V skipping
// Label/LineNumber/Frame (pseudo-instructions); the two previous real ops
// must be DUP then NEW java/util/Random.

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public class PatchRandomCalls {

    private static final String RANDOM_OWNER = "java/util/Random";
    private static final String SEED_SOURCE  = "org/plantumlwasm/runtime/SeedSource";
    private static final String NEXT_DESC    = "()Ljava/util/Random;";

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: PatchRandomCalls --in-place|--overlay <input.jar> <output>");
            System.exit(1);
        }
        final String mode = args[0];
        final Path jar = Paths.get(args[1]);
        final Path out = Paths.get(args[2]);

        if ("--in-place".equals(mode)) {
            rewriteJarInPlace(jar, out);
        } else if ("--overlay".equals(mode)) {
            writeOverlayDir(jar, out);
        } else {
            throw new IllegalArgumentException("unknown mode: " + mode);
        }
    }

    private static void rewriteJarInPlace(Path inJar, Path outJar) throws IOException {
        // in == out possible: read everything into memory before rewriting.
        byte[] jarBytes = Files.readAllBytes(inJar);
        int classCount = 0, patchedCount = 0, siteCount = 0;
        ByteArrayOutputStream buf = new ByteArrayOutputStream(jarBytes.length);
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(jarBytes));
             ZipOutputStream zout = new ZipOutputStream(buf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                final String name = e.getName();
                final byte[] data = readAll(zin);
                byte[] outData = data;
                if (name.endsWith(".class")) {
                    classCount++;
                    PatchResult r = tryPatch(data);
                    if (r != null) { patchedCount++; siteCount += r.sites; outData = r.bytes; }
                }
                ZipEntry ne = new ZipEntry(name);
                if (e.getTime() != -1) ne.setTime(e.getTime());
                zout.putNextEntry(ne);
                zout.write(outData);
                zout.closeEntry();
            }
        }
        Files.write(outJar, buf.toByteArray());
        System.out.println("PatchRandomCalls --in-place: scanned " + classCount
                + " classes, patched " + patchedCount
                + " (" + siteCount + " new Random() sites) -> " + outJar);
    }

    private static void writeOverlayDir(Path inJar, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        int classCount = 0, patchedCount = 0, siteCount = 0;
        List<String> patchedNames = new ArrayList<>();
        try (ZipFile zf = new ZipFile(inJar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                final String name = e.getName();
                if (!name.endsWith(".class")) continue;
                classCount++;
                final byte[] data;
                try (InputStream is = zf.getInputStream(e)) { data = readAll(is); }
                PatchResult r = tryPatch(data);
                if (r == null) continue;
                patchedCount++;
                siteCount += r.sites;
                patchedNames.add(name);
                Path target = outDir.resolve(name);
                if (target.getParent() != null) Files.createDirectories(target.getParent());
                Files.write(target, r.bytes);
            }
        }
        System.out.println("PatchRandomCalls --overlay: scanned " + classCount
                + " classes, patched " + patchedCount
                + " (" + siteCount + " new Random() sites) -> " + outDir);
        for (String n : patchedNames) System.out.println("  " + n);
    }

    private static final class PatchResult {
        final byte[] bytes;
        final int sites;
        PatchResult(byte[] b, int s) { bytes = b; sites = s; }
    }

    /** Rewrites one class; null if no `new Random()` site (no-op). */
    private static PatchResult tryPatch(byte[] classBytes) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        int sites = 0;
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null || mn.instructions.size() == 0) continue;
            // Rule 2 (quote pin, 2026-07-29): Collections.shuffle(List)
            // uses a JDK-INTERNAL Random, out of rule 1's reach -> the crash
            // panel's quote (QuoteUtils.getSomeQuote) was random on the CLI
            // side and different on the wasm side. Rewrites the call into
            // shuffle(List, SeedSource.next()): same pinned shuffle on both
            // sides (the pin acts via --overlay AND --in-place).
            List<AbstractInsnNode> shuffles = new ArrayList<>();
            for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() != Opcodes.INVOKESTATIC) continue;
                MethodInsnNode min = (MethodInsnNode) insn;
                if ("java/util/Collections".equals(min.owner)
                        && "shuffle".equals(min.name)
                        && "(Ljava/util/List;)V".equals(min.desc)) {
                    shuffles.add(insn);
                }
            }
            for (AbstractInsnNode insn : shuffles) {
                mn.instructions.insertBefore(insn, new MethodInsnNode(
                        Opcodes.INVOKESTATIC, SEED_SOURCE, "next", NEXT_DESC, false));
                mn.instructions.set(insn, new MethodInsnNode(
                        Opcodes.INVOKESTATIC, "java/util/Collections", "shuffle",
                        "(Ljava/util/List;Ljava/util/Random;)V", false));
                sites++;
            }
            List<AbstractInsnNode> targets = new ArrayList<>();
            for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() != Opcodes.INVOKESPECIAL) continue;
                MethodInsnNode min = (MethodInsnNode) insn;
                if (!RANDOM_OWNER.equals(min.owner)) continue;
                if (!"<init>".equals(min.name)) continue;
                if (!"()V".equals(min.desc)) continue;

                AbstractInsnNode dup = previousReal(insn);
                AbstractInsnNode neu = previousReal(dup);
                if (dup == null || neu == null) continue;
                if (dup.getOpcode() != Opcodes.DUP) continue;
                if (neu.getOpcode() != Opcodes.NEW) continue;
                if (!RANDOM_OWNER.equals(((TypeInsnNode) neu).desc)) continue;

                targets.add(insn);
            }
            for (AbstractInsnNode insn : targets) {
                AbstractInsnNode dup = previousReal(insn);
                AbstractInsnNode neu = previousReal(dup);
                MethodInsnNode replacement = new MethodInsnNode(
                        Opcodes.INVOKESTATIC, SEED_SOURCE, "next", NEXT_DESC, false);
                mn.instructions.insertBefore(neu, replacement);
                mn.instructions.remove(neu);
                mn.instructions.remove(dup);
                mn.instructions.remove(insn);
                sites++;
            }
        }

        if (sites == 0) return null;

        ClassWriter cw = new RandomFreeClassWriter(
                ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return new PatchResult(cw.toByteArray(), sites);
    }

    /** Recule en sautant Label/LineNumber/Frame (pseudo-instructions). */
    private static AbstractInsnNode previousReal(AbstractInsnNode start) {
        if (start == null) return null;
        AbstractInsnNode p = start.getPrevious();
        while (p != null && (p instanceof LabelNode
                || p instanceof LineNumberNode
                || p instanceof FrameNode)) {
            p = p.getPrevious();
        }
        return p;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }

    /** COMPUTE_FRAMES resolves the hierarchy via Class.forName -
     *  unavailable for plantuml-internal types off the classpath;
     *  conservative fallback java/lang/Object (wider frame, always valid). */
    private static final class RandomFreeClassWriter extends ClassWriter {
        RandomFreeClassWriter(int flags) { super(flags); }
        @Override
        protected String getCommonSuperClass(String type1, String type2) {
            try {
                return super.getCommonSuperClass(type1, type2);
            } catch (Throwable t) {
                return "java/lang/Object";
            }
        }
    }
}
