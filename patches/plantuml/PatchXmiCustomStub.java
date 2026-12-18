// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (xmi-custom-serviceloader-stub).
//
// feature.format.xmi axis: the wire token "xmi" maps to
// FileFormat.XMI_STANDARD (the CLI's -txmi default variant). The XMI_CUSTOM
// (-txmi:custom) and XMI_SCRIPT (-txmi:script) variants are NOT exposed by
// WasmEntry.resolveFormat. Yet net.sourceforge.plantuml.xmi.XmiCucaDiagramCustom
// (XMI_CUSTOM path) loads its service via java.util.ServiceLoader.load(...)
// -> getDeclaredMethods (TeaVM reflection, native not imported under WASI)
// => the LINK fails as soon as createFilesXmi is kept (XMI axis ON). The
// class is NEVER instantiated at runtime (fileFormat == XMI_CUSTOM only):
// we replace the body of its <init> and of transformerXml with
// `throw new UnsupportedOperationException()` - removes the
// ServiceLoader/reflection call, keeps the XMI_STANDARD/ARGO/STAR path
// intact.
//
// Loud failure if the class or a target method is absent (upstream changed).
//
// Usage: java PatchXmiCustomStub <in.jar> <out.jar>   (in may == out)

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
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

public final class PatchXmiCustomStub {

    private static final String TARGET =
            "net/sourceforge/plantuml/xmi/XmiCucaDiagramCustom.class";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchXmiCustomStub <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        boolean[] found = {false};
        int[] stubbed = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) {
                    found[0] = true;
                    data = patch(data, stubbed);
                }
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (!found[0])
            throw new IOException("PatchXmiCustomStub: " + TARGET + " not found - upstream changed?");
        if (stubbed[0] == 0)
            throw new IOException("PatchXmiCustomStub: no method stubbed in " + TARGET + " - upstream changed?");
        System.out.println("PatchXmiCustomStub: stubbed " + stubbed[0]
                + " method(s) in XmiCucaDiagramCustom (ServiceLoader/reflection removed)");
    }

    private static byte[] patch(byte[] classBytes, int[] stubbed) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            // Stub every concrete instance method/ctor (they all transitively
            // reach ServiceLoader or the loaded service). Leave <clinit> alone
            // (it only sets two String constants - no reflection).
            if ("<clinit>".equals(mn.name)) continue;
            mn.instructions.clear();
            if (mn.tryCatchBlocks != null) mn.tryCatchBlocks.clear();
            if (mn.localVariables != null) mn.localVariables.clear();
            if ("<init>".equals(mn.name)) {
                // A constructor must still chain to a super-constructor before
                // it can throw, to keep the verifier happy. super == Object.
                mn.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                mn.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,
                        "java/lang/Object", "<init>", "()V", false));
            }
            mn.instructions.add(new TypeInsnNode(Opcodes.NEW, "java/lang/UnsupportedOperationException"));
            mn.instructions.add(new InsnNode(Opcodes.DUP));
            mn.instructions.add(new LdcInsnNode("xmi:custom not compiled"));
            mn.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,
                    "java/lang/UnsupportedOperationException", "<init>",
                    "(Ljava/lang/String;)V", false));
            mn.instructions.add(new InsnNode(Opcodes.ATHROW));
            mn.maxStack = Math.max(mn.maxStack, 3);
            stubbed[0]++;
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

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toByteArray();
    }
}
