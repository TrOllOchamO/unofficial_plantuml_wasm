// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
//
// Shrinks net.sourceforge.plantuml.PSystemBuilder's PSystemFactory list to
// the strict v1 scope: we KEEP ONLY SequenceDiagramFactory (+ the
// error/version factories the preprocessor requires). Without this, the
// polymorphic diagram.exportDiagram(...) call makes ALL diagram types
// reachable (ditaa, latex/JLaTeXMath, eggs, gantt...), which pulls batik,
// javax.imageio, java.awt.image, ProcessBuilder, MessageDigest, etc. - i.e.
// the reference project's ~485 shims. Cutting the list at the source
// collapses the reachability explosion and the v1 link (sequence + SVG)
// becomes minimal.
//
// This is the build-time materialization of the `feature.factory.*` axis
// (see pom.xml / ARCHITECTURE.md "configurable compilation"). The LIST of
// factories to keep is provided by the -Dfactory.keep system property
// (comma-separated ASM internal names), derived from the feature.factory.*
// flags by the pom. Absent that, we fall back on SequenceDiagramFactory
// alone (v1 scope). Enabling an extra factory makes it reachable (the wasm
// grows, and entries of that type no longer fall into "not supported");
// disabling one removes its subgraph.
//
// Technique (1.2026.6): PSystemBuilder's CONSTRUCTOR <init> (singleton;
// `factories` is an INSTANCE field since v6, no longer a static in <clinit>)
// builds the list through a sequence of UNIFORM blocks:
//     aload 0 ; getfield factories ; new F ; dup ; invokespecial F.<init> ;
//     invokeinterface List.add ; pop
// We remove every block whose F is not in KEEP (span from the ALOAD 0).
// Loud failure if the shape does not match (upstream changed the list).
//
// Usage: java PatchFactoryList <in.jar> <out.jar>   (in may == out)

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchFactoryList {

    private static final String TARGET = "net/sourceforge/plantuml/PSystemBuilder.class";

    // Factories kept by default (v1 scope) if -Dfactory.keep is absent:
    // SequenceDiagramFactory alone. The others (errors/version included) are
    // removed: the v1 path produces either a sequence or the
    // PSystemUnsupported that WasmEntry instantiates itself.
    private static final String DEFAULT_KEEP =
            "net/sourceforge/plantuml/sequencediagram/SequenceDiagramFactory";

    private static Set<String> keepSet() {
        String prop = System.getProperty("factory.keep", DEFAULT_KEEP).trim();
        if (prop.isEmpty()) prop = DEFAULT_KEEP;
        Set<String> keep = new HashSet<>();
        for (String s : prop.split(",")) {
            s = s.trim();
            if (!s.isEmpty()) keep.add(s.replace('.', '/'));
        }
        return keep;
    }

    private static Set<String> KEEP;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchFactoryList <in.jar> <out.jar>  (-Dfactory.keep=a,b,...)");
            System.exit(2);
        }
        KEEP = keepSet();
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(jar.length);
        boolean seen = false;
        int removed = 0, kept = 0;

        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(outBuf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) {
                    seen = true;
                    int[] r = new int[2];
                    data = patch(data, r);
                    removed = r[0];
                    kept = r[1];
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), outBuf.toByteArray());

        if (!seen)
            throw new IOException("PatchFactoryList: " + TARGET + " not found in jar");
        // EXACT invariant, independent of how many factories are kept:
        // every factory block of PSystemBuilder.<init> is either removed or
        // kept, and the pinned 1.2026.6 jar has exactly EXPECTED_BLOCKS of
        // them. The old guard (removed + whitelist size < 50) tolerated up to
        // 8 silently missing blocks because the whitelist may list factories
        // that are wired elsewhere (not <init> blocks).
        if (removed + kept != EXPECTED_BLOCKS)
            throw new IOException("PatchFactoryList: " + (removed + kept)
                    + " factory blocks scanned (removed " + removed + " + kept " + kept
                    + "), expected exactly " + EXPECTED_BLOCKS
                    + " - upstream PSystemBuilder changed?");
        System.out.println("PatchFactoryList: kept " + kept
                + " factory block(s), removed " + removed + " others from PSystemBuilder.<init>");
    }

    /** Factory blocks in the pinned 1.2026.6 PSystemBuilder.<init> (measured). */
    private static final int EXPECTED_BLOCKS = 53;

    private static byte[] patch(byte[] classBytes, int[] removedCount) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        for (MethodNode mn : cn.methods) {
            if (!"<init>".equals(mn.name)) continue;
            InsnList insns = mn.instructions;
            int removed = 0;
            for (AbstractInsnNode insn = insns.getFirst(); insn != null; ) {
                AbstractInsnNode next = insn.getNext();
                // Detect block start: [aload 0 ;] getfield factories ; new F ;
                // dup ; invokespecial F.<init> ; invokeinterface add ; pop
                if (insn instanceof FieldInsnNode
                        && insn.getOpcode() == Opcodes.GETFIELD
                        && "net/sourceforge/plantuml/PSystemBuilder".equals(((FieldInsnNode) insn).owner)
                        && "factories".equals(((FieldInsnNode) insn).name)) {
                    AbstractInsnNode n1 = nextReal(insn);            // new F
                    AbstractInsnNode n2 = n1 == null ? null : nextReal(n1); // dup
                    if (n1 instanceof TypeInsnNode && n1.getOpcode() == Opcodes.NEW
                            && n2 != null && n2.getOpcode() == Opcodes.DUP) {
                        String f = ((TypeInsnNode) n1).desc;
                        // Walk forward to the matching `invokespecial F.<init>(...)`,
                        // allowing constructor-arg-loading insns in between (e.g.
                        // getstatic DiagramType.SALT). Then expect List.add ; pop.
                        AbstractInsnNode init = nextReal(n2);
                        while (init != null
                                && !(init instanceof MethodInsnNode
                                     && init.getOpcode() == Opcodes.INVOKESPECIAL
                                     && "<init>".equals(((MethodInsnNode) init).name)
                                     && f.equals(((MethodInsnNode) init).owner))) {
                            // Bail out if we ran into another block start or List.add
                            // before finding the ctor (defensive - keeps detection tight).
                            if (init instanceof TypeInsnNode && init.getOpcode() == Opcodes.NEW) {
                                init = null;
                                break;
                            }
                            init = nextReal(init);
                        }
                        AbstractInsnNode add = init == null ? null : nextReal(init);
                        AbstractInsnNode pop = add == null ? null : nextReal(add);
                        boolean isBlock = init != null
                                && add instanceof MethodInsnNode && add.getOpcode() == Opcodes.INVOKEINTERFACE
                                && "add".equals(((MethodInsnNode) add).name)
                                && pop != null && pop.getOpcode() == Opcodes.POP;
                        if (isBlock && KEEP.contains(f)) removedCount[1]++;
                        if (isBlock && !KEEP.contains(f)) {
                            AbstractInsnNode after = pop.getNext();
                            // The span includes the ALOAD 0 preceding the
                            // GETFIELD (real one: ASM labels/lines skipped).
                            AbstractInsnNode start = insn.getPrevious();
                            while (start != null && start.getOpcode() < 0)
                                start = start.getPrevious();
                            if (start == null || start.getOpcode() != Opcodes.ALOAD
                                    || ((VarInsnNode) start).var != 0)
                                throw new RuntimeException(
                                        "PatchFactoryList: ALOAD 0 expected before getfield factories (block " + f + ")");
                            AbstractInsnNode cur = start;
                            while (cur != null && cur != after) {
                                AbstractInsnNode rm = cur;
                                cur = cur.getNext();
                                insns.remove(rm);
                            }
                            removed++;
                            next = after;
                        }
                    }
                }
                insn = next;
            }
            removedCount[0] = removed;
            break;
        }

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override protected String getCommonSuperClass(String a, String b) {
                try { return super.getCommonSuperClass(a, b); }
                catch (Throwable t) { return "java/lang/Object"; }
            }
        };
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** Next instruction skipping pseudo-nodes (labels, line numbers, frames). */
    private static AbstractInsnNode nextReal(AbstractInsnNode n) {
        AbstractInsnNode c = n.getNext();
        while (c != null && c.getOpcode() < 0) c = c.getNext();
        return c;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
