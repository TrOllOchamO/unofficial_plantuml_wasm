// PROVENANCE: our own glue (ASM pass), modeled on PatchRandomCalls. Category:
// GLUE (build). Tracked in patches/MANIFEST.md (env-pin).
//
// Walks every .class of the PlantUML jar and rewrites each
//     INVOKESTATIC java/lang/System.getenv(Ljava/lang/String;)Ljava/lang/String;
//     INVOKESTATIC java/lang/System.getenv()Ljava/util/Map;
// to the matching org.plantumlwasm.runtime.EnvSource method. Under TeaVM-WASI
// the real environment is empty; EnvSource serves the host-provided `env:`
// dict of render-puml at the SAME call sites the CLI reads the process
// environment (the %getenv builtin, SecurityUtils.getenv and its
// property-first fallback, GraphvizUtils.getenvImageLimit).
//
// Also rewires the %getenv builtin's gate: in tim/builtin/Getenv, the
//     INVOKEVIRTUAL SecurityProfile.canWeReadThisEnvironmentVariable(String)Z
// call becomes EnvSource.canRead(SecurityProfile, String): host-provided
// variables are always readable by %getenv UNLESS the env: dict sets
// PLANTUML_SECURITY_PROFILE explicitly, which restores the verbatim upstream
// gate. The default profile itself is NOT touched (it is render-sensitive
// beyond %getenv: salt/activity embedded-diagram corpus entries diverge under
// a forced INSECURE default, measured).
//
// Also makes SecurityUtils.current public: getSecurityProfile() lazily caches
// the PLANTUML_SECURITY_PROFILE lookup in that private static, and WasmEntry
// must null it per render (blank slate in the reused wasm memory; a one-shot
// CLI process starts fresh by construction).
//
// Unlike the clock/random pins there is NO --overlay mode: the reference CLI
// must keep reading the REAL process environment (the byte-parity contract is
// `env:` dict ⇔ subprocess environment, set by the test harness).
//
// Fails loudly if no String-variant call site (or the current field) is found
// (upstream changed?).
//
// Usage: java PatchEnvCalls --in-place <in.jar> <out.jar>

import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public class PatchEnvCalls {

    private static final String ENV_SOURCE = "org/plantumlwasm/runtime/EnvSource";

    public static void main(String[] args) throws Exception {
        if (args.length < 3 || !"--in-place".equals(args[0])) {
            System.err.println("usage: PatchEnvCalls --in-place <input.jar> <output.jar>");
            System.exit(1);
        }
        final Path jar = Paths.get(args[1]);
        final Path out = Paths.get(args[2]);
        byte[] all = Files.readAllBytes(jar);
        int[] counts = {0, 0, 0, 0};
        ByteArrayOutputStream buf = new ByteArrayOutputStream(all.length);
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(all));
             ZipOutputStream zout = new ZipOutputStream(buf)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (e.getName().endsWith(".class")) data = patch(data, counts);
                if ("net/sourceforge/plantuml/security/SecurityUtils.class".equals(e.getName()))
                    data = openCurrentField(data, counts);
                if ("net/sourceforge/plantuml/tim/builtin/Getenv.class".equals(e.getName()))
                    data = rewireGetenvGate(data, counts);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        if (counts[0] == 0)
            throw new IOException("PatchEnvCalls: no System.getenv(String) call site found (upstream changed?)");
        if (counts[2] != 1)
            throw new IOException("PatchEnvCalls: SecurityUtils.current field not found (upstream changed?)");
        if (counts[3] == 0)
            throw new IOException("PatchEnvCalls: no canWeReadThisEnvironmentVariable call in Getenv "
                    + "(upstream changed?)");
        Files.write(out, buf.toByteArray());
        System.out.println("PatchEnvCalls: rewrote " + counts[0] + " getenv(String) + "
                + counts[1] + " getenv() call site(s) to EnvSource, SecurityUtils.current made public, "
                + counts[3] + " %getenv gate(s) rewired to EnvSource.canRead");
    }

    private static byte[] patch(byte[] classBytes, int[] counts) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        boolean changed = false;
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (!(in instanceof MethodInsnNode)) continue;
                MethodInsnNode m = (MethodInsnNode) in;
                if (m.getOpcode() != Opcodes.INVOKESTATIC || !"java/lang/System".equals(m.owner)
                        || !"getenv".equals(m.name)) continue;
                if ("(Ljava/lang/String;)Ljava/lang/String;".equals(m.desc)) {
                    m.owner = ENV_SOURCE;
                    counts[0]++;
                    changed = true;
                } else if ("()Ljava/util/Map;".equals(m.desc)) {
                    m.owner = ENV_SOURCE;
                    m.name = "getenvMap";
                    counts[1]++;
                    changed = true;
                }
            }
        }
        if (!changed) return classBytes;
        ClassWriter cw = new ClassWriter(0);
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] openCurrentField(byte[] classBytes, int[] counts) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (FieldNode fn : cn.fields) {
            if ("current".equals(fn.name)
                    && "Lnet/sourceforge/plantuml/security/SecurityProfile;".equals(fn.desc)) {
                fn.access = (fn.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                counts[2]++;
            }
        }
        ClassWriter cw = new ClassWriter(0);
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] rewireGetenvGate(byte[] classBytes, int[] counts) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (!(in instanceof MethodInsnNode)) continue;
                MethodInsnNode m = (MethodInsnNode) in;
                if ("net/sourceforge/plantuml/security/SecurityProfile".equals(m.owner)
                        && "canWeReadThisEnvironmentVariable".equals(m.name)) {
                    m.setOpcode(Opcodes.INVOKESTATIC);
                    m.owner = ENV_SOURCE;
                    m.name = "canRead";
                    m.desc = "(Lnet/sourceforge/plantuml/security/SecurityProfile;Ljava/lang/String;)Z";
                    m.itf = false;
                    counts[3]++;
                }
            }
        }
        ClassWriter cw = new ClassWriter(0);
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
