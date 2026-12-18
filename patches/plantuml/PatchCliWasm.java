// PROVENANCE: our own glue (ASM pass). Category: GLUE (build).
// Tracked in patches/MANIFEST.md (cli-args-wasm).
//
// Makes the upstream CLI argument machinery (net.sourceforge.plantuml.cli)
// linkable under TeaVM-WASI so WasmEntry can feed host-provided argv to the
// SAME parser/assembler the CLI uses (CliParsed.parse + CliOptions: config
// lines for -S/-P/-config/-I/--theme, Defines for -D/-filename,
// FileFormatOption for --format/-darkmode/-nometadata, image index).
//
// Three surgical rewrites:
//   1. CliOptions: the package-private varargs constructor
//      `CliOptions(String...)` (the one that runs the whole flag-to-config
//      assembly) is made public, so org.plantumlwasm.WasmEntry can call it
//      without a same-package bridge class. The private `config` line list is
//      made public too, and the bodies of addInConfig(String) and
//      initInclude(String) (the file-reading entry points of -config/-I and
//      of PLANTUML_DEFAULT_CONFIG_FILENAME) are replaced by a delegation to
//      org.plantumlwasm.runtime.CliConfigFiles, which resolves the path or
//      wildcard pattern against the resources: dict with the SAME rules as
//      upstream FileGroup (there is no filesystem under WASI).
//   2. CliFlag: the enum's immediate-action lambdas and method references
//      point at classes that cannot link under WASI and are meaningless for
//      a single in-memory render:
//        - net.sourceforge.plantuml.swing.ClipboardLoop  (javax.swing)
//        - net.sourceforge.plantuml.stats.StatsUtils     (java.util.prefs,
//          same non-portable machinery as the rejected `license` egg)
//        - net.sourceforge.plantuml.Run.printFonts       (drags the batch CLI)
//        - net.sourceforge.plantuml.preproc.Stdlib.printStdLib (stdout dump)
//        - net.sourceforge.plantuml.cli.OptionPrint (stripped from the jar as
//          JS-only; a dangling method-handle TeaVM tolerates because the
//          action bodies are never invoked, but the reference must go for the
//          class to load on a plain JVM, e.g. GenRefs-side reuse)
//      Every reference to them from CliFlag, whether a direct call inside a
//      lambda body or a Handle in an invokedynamic bootstrap argument, is
//      redirected to org.plantumlwasm.runtime.CliActionStubs.noop with the
//      same descriptor. Render output is unaffected: these actions only ever
//      ran as CLI side effects (GUI clipboard, stats files, stdout listings).
//   3. CliFlag.getDefaultValue() reads the @CliDefaultValue annotation off the
//      enum constant's own field through reflection
//      (CliFlag.class.getField(name()).getAnnotation(...)), which the WASI
//      backend cannot link (Class.getDeclaredFields natives absent). The
//      annotation values are compile-time constants: this pass reads them from
//      the class file itself (FieldNode.visibleAnnotations) and rewrites the
//      method body into a reflection-free `name().equals(...)` chain returning
//      the exact same strings (empty/absent annotation returns null, like the
//      original including its NoSuchFieldException path).
//
// Fails loudly if any rewrite finds nothing (upstream changed shape).
//
// Usage: java PatchCliWasm <in.jar> <out.jar>

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchCliWasm {

    private static final String CLI_OPTIONS = "net/sourceforge/plantuml/cli/CliOptions.class";
    private static final String CLI_FLAG = "net/sourceforge/plantuml/cli/CliFlag.class";
    private static final String STUBS = "org/plantumlwasm/runtime/CliActionStubs";

    private static final Set<String> STUBBED_OWNERS = Set.of(
            "net/sourceforge/plantuml/swing/ClipboardLoop",
            "net/sourceforge/plantuml/stats/StatsUtils",
            "net/sourceforge/plantuml/Run",
            "net/sourceforge/plantuml/preproc/Stdlib",
            "net/sourceforge/plantuml/cli/OptionPrint");

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchCliWasm <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] ctorMade = {0};
        int[] refsStubbed = {0};
        int[] defaults = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (CLI_OPTIONS.equals(e.getName())) data = patchCtor(data, ctorMade);
                if (CLI_FLAG.equals(e.getName())) data = patchActions(data, refsStubbed, defaults);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        // 121 = ctor public (1) + the two file-reading bodies delegated (10
        // each) + the config field made public (100): every rewrite found.
        if (ctorMade[0] != 121)
            throw new IOException("PatchCliWasm: CliOptions rewrites incomplete (score " + ctorMade[0]
                    + ", expected 121: ctor 1 + addInConfig/initInclude 10 each + config field 100"
                    + " (upstream changed?)");
        if (refsStubbed[0] == 0)
            throw new IOException("PatchCliWasm: no non-portable action reference found in CliFlag "
                    + "(upstream changed?)");
        Files.write(Paths.get(args[1]), out.toByteArray());
        System.out.println("PatchCliWasm: CliOptions(String...) + config field made public, "
                + "addInConfig/initInclude delegated to CliConfigFiles, "
                + refsStubbed[0] + " non-portable action reference(s) stubbed, "
                + defaults[0] + " @CliDefaultValue constant(s) inlined in CliFlag.getDefaultValue");
    }

    private static byte[] patchCtor(byte[] classBytes, int[] made) {
        ClassNode cn = read(classBytes);
        for (MethodNode mn : cn.methods) {
            if ("<init>".equals(mn.name) && "([Ljava/lang/String;)V".equals(mn.desc)) {
                mn.access = (mn.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                made[0]++;
            }
            if (("addInConfig".equals(mn.name) || "initInclude".equals(mn.name))
                    && "(Ljava/lang/String;)V".equals(mn.desc)) {
                InsnList il = new InsnList();
                il.add(new VarInsnNode(Opcodes.ALOAD, 0));
                il.add(new VarInsnNode(Opcodes.ALOAD, 1));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "org/plantumlwasm/runtime/CliConfigFiles", mn.name,
                        "(Lnet/sourceforge/plantuml/cli/CliOptions;Ljava/lang/String;)V", false));
                il.add(new InsnNode(Opcodes.RETURN));
                mn.instructions = il;
                mn.tryCatchBlocks.clear();
                mn.localVariables = null;
                mn.maxStack = 2;
                mn.maxLocals = 2;
                made[0] += 10;
            }
        }
        for (FieldNode fn : cn.fields) {
            if ("config".equals(fn.name) && "Ljava/util/List;".equals(fn.desc)) {
                fn.access = (fn.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                made[0] += 100;
            }
        }
        return write(cn);
    }

    private static byte[] patchActions(byte[] classBytes, int[] stubbed, int[] defaults) {
        ClassNode cn = read(classBytes);
        rewriteGetDefaultValue(cn, defaults);
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode m = (MethodInsnNode) in;
                    if (m.getOpcode() == Opcodes.INVOKESTATIC && STUBBED_OWNERS.contains(m.owner)) {
                        m.owner = STUBS;
                        m.name = "noop";
                        stubbed[0]++;
                    }
                } else if (in instanceof InvokeDynamicInsnNode) {
                    InvokeDynamicInsnNode indy = (InvokeDynamicInsnNode) in;
                    for (int i = 0; i < indy.bsmArgs.length; i++) {
                        if (indy.bsmArgs[i] instanceof Handle) {
                            Handle h = (Handle) indy.bsmArgs[i];
                            if (STUBBED_OWNERS.contains(h.getOwner())) {
                                indy.bsmArgs[i] = new Handle(Opcodes.H_INVOKESTATIC, STUBS,
                                        "noop", h.getDesc(), false);
                                stubbed[0]++;
                            }
                        }
                    }
                }
            }
        }
        return write(cn);
    }

    private static void rewriteGetDefaultValue(ClassNode cn, int[] defaults) {
        Map<String, String> values = new LinkedHashMap<>();
        for (FieldNode fn : cn.fields) {
            if (fn.visibleAnnotations == null) continue;
            for (AnnotationNode an : fn.visibleAnnotations) {
                if (!"Lnet/sourceforge/plantuml/cli/CliDefaultValue;".equals(an.desc)) continue;
                for (int i = 0; an.values != null && i + 1 < an.values.size(); i += 2) {
                    if ("value".equals(an.values.get(i)) && an.values.get(i + 1) instanceof String) {
                        String v = (String) an.values.get(i + 1);
                        if (!v.isEmpty()) values.put(fn.name, v);
                    }
                }
            }
        }
        MethodNode target = null;
        for (MethodNode mn : cn.methods)
            if ("getDefaultValue".equals(mn.name) && "()Ljava/lang/String;".equals(mn.desc)) target = mn;
        if (target == null || values.isEmpty())
            throw new IllegalStateException("PatchCliWasm: getDefaultValue or @CliDefaultValue constants not found "
                    + "in CliFlag (upstream changed?)");
        InsnList il = new InsnList();
        il.add(new VarInsnNode(Opcodes.ALOAD, 0));
        il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, cn.name, "name", "()Ljava/lang/String;", false));
        il.add(new VarInsnNode(Opcodes.ASTORE, 1));
        for (Map.Entry<String, String> e : values.entrySet()) {
            LabelNode next = new LabelNode();
            il.add(new VarInsnNode(Opcodes.ALOAD, 1));
            il.add(new LdcInsnNode(e.getKey()));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals",
                    "(Ljava/lang/Object;)Z", false));
            il.add(new JumpInsnNode(Opcodes.IFEQ, next));
            il.add(new LdcInsnNode(e.getValue()));
            il.add(new InsnNode(Opcodes.ARETURN));
            il.add(next);
        }
        il.add(new InsnNode(Opcodes.ACONST_NULL));
        il.add(new InsnNode(Opcodes.ARETURN));
        target.instructions = il;
        target.tryCatchBlocks.clear();
        target.localVariables = null;
        target.maxStack = 2;
        target.maxLocals = 2;
        defaults[0] = values.size();
    }

    private static ClassNode read(byte[] classBytes) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        return cn;
    }

    private static byte[] write(ClassNode cn) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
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
