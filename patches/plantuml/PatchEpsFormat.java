// PROVENANCE: home-grown glue (ASM pass). Category: GLUE (build).
// Traced in patches/MANIFEST.md (eps-format-leading-zero).
//
// WORKS AROUND a TeaVM-WASI classlib Formatter bug on floats < 1.
//
// net.sourceforge.plantuml.klimt.drawing.eps.EpsGraphics.formatSimple4(double)
// and formatSimple2(double) format EPS colors/coordinates via
//     String.format(Locale.US, "%1.4f", v)   (resp. "%1.2f")
// then strip trailing zeros with a regex. The width flag `1` (width=1)
// triggers in org.teavm.classlib.java.util.TFormatter.formatFloat the path
//     predictDecimalSize() = width - (precision+1) = 1 - 5 = -4
//     format.setMaximumIntegerDigits(-4)
// which DROPS the integer digit `0` -> "0.0900" becomes ".0900" -> ".09".
// The upstream JDK treats width=1 as a MINIMUM width (already exceeded) and
// keeps "0.0900" -> "0.09". Hence the divergence ".09" (ours) vs "0.09"
// (CLI) on ALL EPS/Tikz colors (TikzGraphics.format delegates to
// EpsGraphics.formatSimple4).
//
// SAFE FIX: rewrite the format string constants "%1.4f"->"%.4f" and
// "%1.2f"->"%.2f" (removes the width-1 flag). Without a width, TFormatter
// does NOT take the predictDecimalSize/setMaximumIntegerDigits path => the
// integer `0` is kept. For the JDK, width=1 and no-width are equivalent
// here (the formatted value always exceeds 1 character) => no divergence on
// the reference side.
//
// Blast radius: these two constants exist ONLY in EpsGraphics (verified on
// the 1.2026.2 jar); affects only EPS and LaTeX/Tikz. Loud failure if
// absent.
//
// Usage : java PatchEpsFormat <in.jar> <out.jar>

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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class PatchEpsFormat {

    private static final String TARGET = "net/sourceforge/plantuml/klimt/drawing/eps/EpsGraphics.class";

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: PatchEpsFormat <in.jar> <out.jar>");
            System.exit(2);
        }
        byte[] jar = Files.readAllBytes(Paths.get(args[0]));
        int[] rewrites = {0};
        ByteArrayOutputStream out = new ByteArrayOutputStream(jar.length);
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream zout = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                byte[] data = readAll(zin);
                if (TARGET.equals(e.getName())) data = patch(data, rewrites);
                zout.putNextEntry(new ZipEntry(e.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        Files.write(Paths.get(args[1]), out.toByteArray());
        if (rewrites[0] != 2)
            throw new IOException("PatchEpsFormat: expected 2 format-string rewrites in EpsGraphics, got "
                    + rewrites[0] + " - upstream EpsGraphics changed?");
        System.out.println("PatchEpsFormat: rewrote %1.4f->%.4f and %1.2f->%.2f in EpsGraphics (leading-zero fix)");
    }

    private static byte[] patch(byte[] classBytes, int[] rewrites) {
        ClassReader cr = new ClassReader(classBytes);
        ClassNode cn = new ClassNode();
        cr.accept(cn, 0);
        for (MethodNode mn : cn.methods) {
            if (mn.instructions == null) continue;
            for (AbstractInsnNode in : mn.instructions.toArray()) {
                if (in instanceof LdcInsnNode) {
                    LdcInsnNode ldc = (LdcInsnNode) in;
                    if ("%1.4f".equals(ldc.cst)) { ldc.cst = "%.4f"; rewrites[0]++; }
                    else if ("%1.2f".equals(ldc.cst)) { ldc.cst = "%.2f"; rewrites[0]++; }
                }
            }
        }
        ClassWriter cw = new ClassWriter(0);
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
