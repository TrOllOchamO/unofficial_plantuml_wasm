// PROVENANCE: our own glue (ASM pass). Category: GLUE (build).
// Tracked in patches/MANIFEST.md (resource-builtins).
//
// The outside-world preprocessor builtins read the filesystem, dead under
// WASI: %load_json silently fell back to its default JSON and %file_exists
// to false while the CLI reads real files (found by the divergence hunt,
// same family as the !includesub silent no-op). Their bodies are delegated
// to org.plantumlwasm.runtime.ResourceBuiltins, which resolves the reference
// in the resources: dict (stdlib and URL legs preserved verbatim):
//   - LoadJson.loadJsonData(String,String)  -> ResourceBuiltins.loadJsonData
//   - FileExists.executeReturnFunction(...) -> ResourceBuiltins.fileExists
//
// Fails loudly if either method is missing (upstream changed shape).
//
// Usage: java PatchResourceBuiltins <in.jar> <out.jar>

import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public class PatchResourceBuiltins {

    private static final String GLUE = "org/plantumlwasm/runtime/ResourceBuiltins";
    private static final String LOAD_JSON = "net/sourceforge/plantuml/tim/builtin/LoadJson.class";
    private static final String FILE_EXISTS = "net/sourceforge/plantuml/tim/builtin/FileExists.class";
    private static final String EXEC_DESC =
            "(Lnet/sourceforge/plantuml/tim/TContext;Lnet/sourceforge/plantuml/tim/TMemory;"
            + "Lnet/sourceforge/plantuml/text/StringLocated;Ljava/util/List;Ljava/util/Map;)"
            + "Lnet/sourceforge/plantuml/tim/expression/TValue;";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchResourceBuiltins <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] done = {0, 0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (LOAD_JSON.equals(e.getName())) data = patchLoadJson(data, done);
                if (FILE_EXISTS.equals(e.getName())) data = patchFileExists(data, done);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        if (done[0] != 1 || done[1] != 1)
            throw new IOException("PatchResourceBuiltins: loadJsonData=" + done[0]
                    + " fileExists=" + done[1] + " rewritten, expected 1+1 (upstream changed?)");
        Files.write(Paths.get(args[1]), out.toByteArray());
        System.out.println("PatchResourceBuiltins: %load_json and %file_exists delegated to ResourceBuiltins");
    }

    private static byte[] patchLoadJson(byte[] classBytes, int[] done) {
        ClassNode cn = read(classBytes);
        for (MethodNode mn : cn.methods) {
            if ("loadJsonData".equals(mn.name)
                    && "(Ljava/lang/String;Ljava/lang/String;)Lnet/sourceforge/plantuml/json/JsonValue;".equals(mn.desc)) {
                InsnList il = new InsnList();
                il.add(new VarInsnNode(Opcodes.ALOAD, 1));
                il.add(new VarInsnNode(Opcodes.ALOAD, 2));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GLUE, "loadJsonData",
                        "(Ljava/lang/String;Ljava/lang/String;)Lnet/sourceforge/plantuml/json/JsonValue;", false));
                il.add(new InsnNode(Opcodes.ARETURN));
                mn.instructions = il;
                mn.tryCatchBlocks.clear();
                mn.localVariables = null;
                mn.maxStack = 2;
                mn.maxLocals = 3;
                done[0]++;
            }
        }
        return write(cn);
    }

    private static byte[] patchFileExists(byte[] classBytes, int[] done) {
        ClassNode cn = read(classBytes);
        for (MethodNode mn : cn.methods) {
            if ("executeReturnFunction".equals(mn.name) && EXEC_DESC.equals(mn.desc)) {
                InsnList il = new InsnList();
                il.add(new VarInsnNode(Opcodes.ALOAD, 4));
                il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GLUE, "fileExists",
                        "(Ljava/util/List;)Lnet/sourceforge/plantuml/tim/expression/TValue;", false));
                il.add(new InsnNode(Opcodes.ARETURN));
                mn.instructions = il;
                mn.tryCatchBlocks.clear();
                mn.localVariables = null;
                mn.maxStack = 1;
                mn.maxLocals = 6;
                done[1]++;
            }
        }
        return write(cn);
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
        byte[] b = new byte[8192];
        int n;
        while ((n = is.read(b)) > 0) baos.write(b, 0, n);
        return baos.toByteArray();
    }
}
