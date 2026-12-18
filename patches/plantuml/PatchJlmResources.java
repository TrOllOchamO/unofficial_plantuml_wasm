// PROVENANCE: home-grown ASM patch (feature.factory.math gate). Category: PATCH.
/*
 * Reroutes, in ALL org/scilab/** classes (vendored jlatexmath), the
 * `Class.getResourceAsStream(String)` invocation to
 * `JlmResources.getResourceAsStream(Class, String)`: the [Class, String]
 * stack matches exactly, only the opcode changes (invokevirtual ->
 * invokestatic). Under WASI the classpath does not exist; the bytes come
 * from the VERBATIM JlmData embed (generated from the pristine jar), the
 * JDK's package-relative resolution is reproduced by JlmResources.
 * LOUD failure if no site is rewritten (unexpected jar).
 */
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

public final class PatchJlmResources {

    static int sites = 0;

    public static void main(String[] args) throws IOException {
        if (args.length != 2) { System.err.println("usage: PatchJlmResources <in.jar> <out.jar>"); System.exit(2); }
        Path jar = Path.of(args[0]);
        Path outJar = Path.of(args[1]);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        int patchedClasses = 0;
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> e = zf.entries();
            while (e.hasMoreElements()) {
                ZipEntry ze = e.nextElement();
                byte[] data = zf.getInputStream(ze).readAllBytes();
                if (ze.getName().startsWith("org/scilab/") && ze.getName().endsWith(".class")) {
                    int before = sites;
                    data = patch(data);
                    if (sites > before) patchedClasses++;
                }
                entries.put(ze.getName(), data);
            }
        }
        if (sites == 0) { System.err.println("PatchJlmResources: NO getResourceAsStream site rewritten (unexpected jar)"); System.exit(1); }
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outJar))) {
            for (Map.Entry<String, byte[]> en : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(en.getKey());
                out.putNextEntry(ze);
                out.write(en.getValue());
                out.closeEntry();
            }
        }
        System.out.println("PatchJlmResources: " + sites + " site(s) getResourceAsStream -> JlmResources in "
                + patchedClasses + " classe(s) org/scilab/**");
    }

    static byte[] patch(byte[] classData) {
        ClassReader cr = new ClassReader(classData);
        ClassWriter cw = new ClassWriter(cr, 0);
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, name, desc, sig, ex)) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mname, String mdesc, boolean itf) {
                        if (opcode == Opcodes.INVOKEVIRTUAL && owner.equals("java/lang/Class")
                                && mname.equals("getResourceAsStream")
                                && mdesc.equals("(Ljava/lang/String;)Ljava/io/InputStream;")) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "org/plantumlwasm/embed/JlmResources", "getResourceAsStream",
                                    "(Ljava/lang/Class;Ljava/lang/String;)Ljava/io/InputStream;", false);
                            sites++;
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mname, mdesc, itf);
                    }
                };
            }
        }, 0);
        return cw.toByteArray();
    }
}
