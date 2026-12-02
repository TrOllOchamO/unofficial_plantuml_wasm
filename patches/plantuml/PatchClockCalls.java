// PROVENANCE: ported from the reference project's PatchClockCalls
// (target package rewritten com.example->org.plantumlwasm). Category: ASM (build).
//
// Walks every .class entry of a PlantUML JAR and rewrites every
// wall-clock read found, redirecting it to a single static pin point:
// org/plantumlwasm/runtime/ClockSource.
//
// Seven shapes are captured:
//
//   System.currentTimeMillis()J
//       -> ClockSource.currentTimeMillis()J
//   LocalDate.now()Ljava/time/LocalDate;
//       -> ClockSource.localDate()Ljava/time/LocalDate;
//   LocalDate.now(Ljava/time/ZoneId;)Ljava/time/LocalDate;
//       -> ClockSource.localDate(Ljava/time/ZoneId;)Ljava/time/LocalDate;
//   LocalDateTime.now()Ljava/time/LocalDateTime;
//       -> ClockSource.localDateTime()Ljava/time/LocalDateTime;
//   LocalDateTime.now(Ljava/time/ZoneId;)Ljava/time/LocalDateTime;
//       -> ClockSource.localDateTime(Ljava/time/ZoneId;)Ljava/time/LocalDateTime;
//   Instant.now()Ljava/time/Instant;
//       -> ClockSource.instant()Ljava/time/Instant;
//   NEW java/util/Date / DUP / INVOKESPECIAL java/util/Date.<init>()V
//       -> INVOKESTATIC ClockSource.date()Ljava/util/Date;
//
// The first six are simple owner/name swaps on an existing INVOKESTATIC:
// arity, return type and stack frame preserved. The seventh follows the
// NEW + DUP + INVOKESPECIAL shape: the allocation pair is removed and a
// single INVOKESTATIC is emitted whose return value lands on the stack
// in place of the duplicated uninitialized ref.
//
// Why JAR-wide rather than an allowlist: any wall-clock read can leak
// into the rendered SVG through unaudited paths. Pinning wide makes the
// contract trivial: pin `ClockSource.nowMs` once at render entry, every
// clock read in the JAR reads that value. Non-semantic sites (Log
// timestamps, duration metrics) become deterministic strings on stderr
// that the SVG never sees.
//
// Self-exclusion: the ClockSource runtime class is itself excluded via
// SKIP_CLASSES (its System.currentTimeMillis() fallback would recurse).
//
// Two output modes:
//   --in-place : writes a NEW jar at <out> with all entries rewritten.
//                Used by StripPlantumlDriver.java on the patched jar ->
//                the wasm takes the same retargets.
//   --overlay  : writes only the rewritten .class files into <out> as a
//                mirror tree of the JAR. GenRefs.java prepends this dir
//                to the CLI wrapper's classpath; unchanged classes
//                resolve through the JAR.

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public class PatchClockCalls {

    private static final String TARGET_OWNER =
            "org/plantumlwasm/runtime/ClockSource";
    private static final String DATE_OWNER = "java/util/Date";

    // Classes NOT to rewrite. ClockSource itself: its fallback call to
    // the real JDK would recurse on the retargeted call. The JAR does not
    // contain ClockSource (the runtime class lives in our src /
    // cli-overlay), but the guard keeps the patcher safe if someone ever
    // re-bundles the runtime into a JAR.
    private static final Set<String> SKIP_CLASSES = Set.of(
            "org/plantumlwasm/runtime/ClockSource.class");

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: PatchClockCalls --in-place|--overlay <input.jar> <output>");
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
        Files.createDirectories(outJar.getParent() == null ? Paths.get(".") : outJar.getParent());
        final Tally tally = new Tally();
        int classCount = 0;
        // Input and output jar may be the same path (in-place ASM pass
        // chain). Read everything into memory first so we never write into
        // a file we are still reading.
        final List<String> names = new ArrayList<>();
        final List<byte[]> datas = new ArrayList<>();
        final List<Long> times = new ArrayList<>();
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(inJar))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                names.add(e.getName());
                datas.add(readAll(zin));
                times.add(e.getTime());
            }
        }
        try (ZipOutputStream zout = new ZipOutputStream(Files.newOutputStream(outJar))) {
            for (int i = 0; i < names.size(); i++) {
                final String name = names.get(i);
                final byte[] data = datas.get(i);
                final byte[] outData;
                if (name.endsWith(".class") && !SKIP_CLASSES.contains(name)) {
                    classCount++;
                    PatchResult r = tryPatch(data, name);
                    if (r != null) {
                        tally.merge(r, name);
                        outData = r.bytes;
                    } else {
                        outData = data;
                    }
                } else {
                    outData = data;
                }
                ZipEntry ne = new ZipEntry(name);
                if (times.get(i) != -1) ne.setTime(times.get(i));
                zout.putNextEntry(ne);
                zout.write(outData);
                zout.closeEntry();
            }
        }
        System.out.println("PatchClockCalls --in-place: scanned " + classCount
                + " classes -> " + outJar);
        tally.report();
    }

    private static void writeOverlayDir(Path inJar, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        final Tally tally = new Tally();
        int classCount = 0;
        try (ZipFile zf = new ZipFile(inJar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                final String name = e.getName();
                if (!name.endsWith(".class")) continue;
                if (SKIP_CLASSES.contains(name)) continue;
                classCount++;
                final byte[] data;
                try (InputStream is = zf.getInputStream(e)) {
                    data = readAll(is);
                }
                PatchResult r = tryPatch(data, name);
                if (r == null) continue;
                tally.merge(r, name);
                Path target = outDir.resolve(name);
                if (target.getParent() != null) Files.createDirectories(target.getParent());
                Files.write(target, r.bytes);
            }
        }
        System.out.println("PatchClockCalls --overlay: scanned " + classCount
                + " classes -> " + outDir);
        tally.report();
    }

    private static final class Tally {
        int currentTimeMillis;
        int localDateZero;
        int localDateZone;
        int localDateTimeZero;
        int localDateTimeZone;
        int instantNow;
        int newDate;
        final List<String> touched = new ArrayList<>();

        void merge(PatchResult r, String name) {
            currentTimeMillis += r.currentTimeMillis;
            localDateZero    += r.localDateZero;
            localDateZone    += r.localDateZone;
            localDateTimeZero += r.localDateTimeZero;
            localDateTimeZone += r.localDateTimeZone;
            instantNow       += r.instantNow;
            newDate          += r.newDate;
            touched.add(name + " (" + r.totalSites() + ")");
        }

        void report() {
            int total = currentTimeMillis + localDateZero + localDateZone
                    + localDateTimeZero + localDateTimeZone + instantNow + newDate;
            System.out.println("  patched " + touched.size() + " classes ("
                    + total + " sites total)");
            System.out.println("    System.currentTimeMillis() : " + currentTimeMillis);
            System.out.println("    LocalDate.now()            : " + localDateZero);
            System.out.println("    LocalDate.now(ZoneId)      : " + localDateZone);
            System.out.println("    LocalDateTime.now()        : " + localDateTimeZero);
            System.out.println("    LocalDateTime.now(ZoneId)  : " + localDateTimeZone);
            System.out.println("    Instant.now()              : " + instantNow);
            System.out.println("    new Date()                 : " + newDate);
        }
    }

    private static final class PatchResult {
        byte[] bytes;
        int currentTimeMillis;
        int localDateZero;
        int localDateZone;
        int localDateTimeZero;
        int localDateTimeZone;
        int instantNow;
        int newDate;
        int totalSites() {
            return currentTimeMillis + localDateZero + localDateZone
                    + localDateTimeZero + localDateTimeZone + instantNow + newDate;
        }
    }

    private static PatchResult tryPatch(byte[] classBytes, String entryName) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);

        PatchResult r = new PatchResult();
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null || mn.instructions.size() == 0) continue;
            patchMethod(mn, r);
        }

        if (r.totalSites() == 0) return null;

        // Date rewrites change the stack (-NEW -DUP +return) -> we need
        // COMPUTE_FRAMES + COMPUTE_MAXS for any method that touched a Date
        // site. For the six pure swaps the stack is identical ->
        // ClassWriter(0) would do, but ASM granularity is per-class. We
        // recompute as soon as ONE Date site was rewritten.
        final ClassWriter cw = (r.newDate > 0)
                ? new SafeClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                : new ClassWriter(0);
        cn.accept(cw);
        r.bytes = cw.toByteArray();
        return r;
    }

    private static void patchMethod(MethodNode mn, PatchResult r) {
        List<AbstractInsnNode> dateTargets = new ArrayList<>();

        for (AbstractInsnNode insn = mn.instructions.getFirst();
             insn != null; insn = insn.getNext()) {
            final int op = insn.getOpcode();
            if (op == Opcodes.INVOKESTATIC) {
                MethodInsnNode min = (MethodInsnNode) insn;
                if ("java/lang/System".equals(min.owner)
                        && "currentTimeMillis".equals(min.name)
                        && "()J".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    r.currentTimeMillis++;
                } else if ("java/time/LocalDate".equals(min.owner)
                        && "now".equals(min.name)
                        && "()Ljava/time/LocalDate;".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    min.name  = "localDate";
                    r.localDateZero++;
                } else if ("java/time/LocalDate".equals(min.owner)
                        && "now".equals(min.name)
                        && "(Ljava/time/ZoneId;)Ljava/time/LocalDate;".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    min.name  = "localDate";
                    r.localDateZone++;
                } else if ("java/time/LocalDateTime".equals(min.owner)
                        && "now".equals(min.name)
                        && "()Ljava/time/LocalDateTime;".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    min.name  = "localDateTime";
                    r.localDateTimeZero++;
                } else if ("java/time/LocalDateTime".equals(min.owner)
                        && "now".equals(min.name)
                        && "(Ljava/time/ZoneId;)Ljava/time/LocalDateTime;".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    min.name  = "localDateTime";
                    r.localDateTimeZone++;
                } else if ("java/time/Instant".equals(min.owner)
                        && "now".equals(min.name)
                        && "()Ljava/time/Instant;".equals(min.desc)) {
                    min.owner = TARGET_OWNER;
                    min.name  = "instant";
                    r.instantNow++;
                }
                continue;
            }
            if (op == Opcodes.INVOKESPECIAL) {
                MethodInsnNode min = (MethodInsnNode) insn;
                if (!DATE_OWNER.equals(min.owner)) continue;
                if (!"<init>".equals(min.name)) continue;
                if (!"()V".equals(min.desc)) continue;

                AbstractInsnNode dup = previousReal(insn);
                AbstractInsnNode neu = previousReal(dup);
                if (dup == null || neu == null) continue;
                if (dup.getOpcode() != Opcodes.DUP) continue;
                if (neu.getOpcode() != Opcodes.NEW) continue;
                if (!DATE_OWNER.equals(((TypeInsnNode) neu).desc)) continue;
                dateTargets.add(insn);
            }
        }
        for (AbstractInsnNode insn : dateTargets) {
            AbstractInsnNode dup = previousReal(insn);
            AbstractInsnNode neu = previousReal(dup);
            MethodInsnNode replacement = new MethodInsnNode(
                    Opcodes.INVOKESTATIC, TARGET_OWNER, "date",
                    "()Ljava/util/Date;", false);
            mn.instructions.insertBefore(neu, replacement);
            mn.instructions.remove(neu);
            mn.instructions.remove(dup);
            mn.instructions.remove(insn);
            r.newDate++;
        }
    }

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

    private static final class SafeClassWriter extends ClassWriter {
        SafeClassWriter(int flags) { super(flags); }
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
