// PROVENANCE: our code (ASM pass, cousin of PatchRandomCalls). Category:
// GLUE (build, ASM pass).
//
// Makes @startflow's emission order DETERMINISTIC. FlowDiagram and the golem
// placement engine index their tiles with Map<Tile, ...>
// (FlowDiagram.tilesBoxes, golem.TilesField.positions) whose Tile keys use
// the IDENTITY hashCode (Object.hashCode = HotSpot address): their iteration
// order varied run to run, on the CLI side as on the wasm side, so the only
// possible parity was on the SORTED CONTENT (factory-flow smoke). Here we
// rewrite those two `new HashMap()` into `new LinkedHashMap()`: same
// declared type (java.util.Map), but iteration now follows INSERTION order
// (deterministic, dictated by parsing). The pin acts on BOTH sides of the
// byte-identity contract (like PatchRandomCalls):
//   --in-place : wasm jar (StripPlantumlDriver).
//   --overlay  : reference CLI classpath (GenRefs.java).
// Scope STRICTLY the two classes concerned: no other HashMap touched.
//
// Detection: INVOKESPECIAL java/util/HashMap.<init>()V preceded (skipping
// pseudo-instructions) by DUP then NEW java/util/HashMap.

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public class PatchFlowOrder {

    private static final String HASHMAP = "java/util/HashMap";
    private static final String LINKED = "java/util/LinkedHashMap";

    /** Classes whose identity-keyed Map<Tile,...> drive the output. */
    private static final Set<String> TARGET_CLASSES = Set.of(
        "net/sourceforge/plantuml/flowdiagram/FlowDiagram",
        "net/sourceforge/plantuml/golem/TilesField");

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: PatchFlowOrder --in-place|--overlay <input.jar> <output>");
            System.exit(1);
        }
        final String mode = args[0];
        final Path jar = Paths.get(args[1]);
        final Path out = Paths.get(args[2]);
        if ("--in-place".equals(mode)) rewriteJarInPlace(jar, out);
        else if ("--overlay".equals(mode)) writeOverlayDir(jar, out);
        else throw new IllegalArgumentException("unknown mode: " + mode);
    }

    private static void rewriteJarInPlace(Path inJar, Path outJar) throws IOException {
        byte[] jarBytes = Files.readAllBytes(inJar);
        int patchedCount = 0, siteCount = 0;
        ByteArrayOutputStream buf = new ByteArrayOutputStream(jarBytes.length);
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(jarBytes));
             ZipOutputStream zout = new ZipOutputStream(buf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                final String name = e.getName();
                final byte[] data = readAll(zin);
                byte[] outData = data;
                if (name.endsWith(".class")) {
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
        System.out.println("PatchFlowOrder --in-place: patched " + patchedCount
                + " classes (" + siteCount + " HashMap->LinkedHashMap sites) -> " + outJar);
    }

    private static void writeOverlayDir(Path inJar, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        int patchedCount = 0, siteCount = 0;
        List<String> patchedNames = new ArrayList<>();
        try (ZipFile zf = new ZipFile(inJar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                final String name = e.getName();
                if (!name.endsWith(".class")) continue;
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
        System.out.println("PatchFlowOrder --overlay: patched " + patchedCount
                + " classes (" + siteCount + " HashMap->LinkedHashMap sites) -> " + outDir);
        for (String n : patchedNames) System.out.println("  " + n);
    }

    private static final class PatchResult {
        final byte[] bytes; final int sites;
        PatchResult(byte[] b, int s) { bytes = b; sites = s; }
    }

    private static PatchResult tryPatch(byte[] classBytes) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        if (!TARGET_CLASSES.contains(cn.name)) return null;

        int sites = 0;
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null || mn.instructions.size() == 0) continue;
            List<AbstractInsnNode> inits = new ArrayList<>();
            for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() != Opcodes.INVOKESPECIAL) continue;
                MethodInsnNode min = (MethodInsnNode) insn;
                if (!HASHMAP.equals(min.owner) || !"<init>".equals(min.name) || !"()V".equals(min.desc))
                    continue;
                AbstractInsnNode dup = previousReal(insn);
                AbstractInsnNode neu = previousReal(dup);
                if (dup == null || neu == null) continue;
                if (dup.getOpcode() != Opcodes.DUP) continue;
                if (neu.getOpcode() != Opcodes.NEW) continue;
                if (!HASHMAP.equals(((TypeInsnNode) neu).desc)) continue;
                inits.add(insn);
            }
            for (AbstractInsnNode insn : inits) {
                AbstractInsnNode neu = previousReal(previousReal(insn));
                ((TypeInsnNode) neu).desc = LINKED;
                ((MethodInsnNode) insn).owner = LINKED;
                sites++;
            }
        }
        if (sites == 0) return null;
        ClassWriter cw = new SafeClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return new PatchResult(cw.toByteArray(), sites);
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode start) {
        if (start == null) return null;
        AbstractInsnNode p = start.getPrevious();
        while (p != null && (p instanceof LabelNode || p instanceof LineNumberNode || p instanceof FrameNode))
            p = p.getPrevious();
        return p;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }

    private static final class SafeClassWriter extends ClassWriter {
        SafeClassWriter(int flags) { super(flags); }
        @Override
        protected String getCommonSuperClass(String t1, String t2) {
            try { return super.getCommonSuperClass(t1, t2); }
            catch (Throwable t) { return "java/lang/Object"; }
        }
    }
}
