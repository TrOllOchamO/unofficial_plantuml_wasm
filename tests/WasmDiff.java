// PROVENANCE: in-house harness (wasm-vs-JVM differential). Category: HARNESS (debug).
// Source-launch: `java tests/WasmDiff.java <probe> [input]`.
//
// Runs the SAME probe (org.plantumlwasm.probe.Probes) on BOTH sides:
//   - JVM: compiles Probes + the Marlin port (src + target/generated-sources)
//     and runs `Probes <probe> <input>` (reference toolchain = javac + HotSpot).
//   - WASM: writes a `PROBE:<probe>\n<input>` source, renders it via
//     third-party/wasmtime/wasmdbg (the SAME wasm as Typst), grabs the output.
// Then DIFF: identical => no toolchain divergence on this computation; else
// the first differing line pinpoints the TeaVM compilation bug.
//
// Provenance proves the SOURCE is byte-identical to upstream; this harness is
// its BEHAVIORAL COUNTERPART. Outputs (full-precision paths) can be chained
// (one probe's output = the next one's input) to replay a call sequence.
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class WasmDiff {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) { System.err.println("usage: WasmDiff <probe> [input]"); System.exit(2); }
        final String probe = args[0];
        String input = args.length > 1 ? args[1] : "";
        if (input.startsWith("@")) {   // chaining: input = output of a previous probe
            input = Files.readString(Path.of(input.substring(1)), StandardCharsets.UTF_8);
        }

        final String jvm = runJvm(probe, input);
        final String wasm = runWasm(probe, input);

        System.out.println("=== JVM ===\n" + jvm);
        System.out.println("=== WASM ===\n" + wasm);
        diff(jvm, wasm);
    }

    // ---- JVM: compile Probes + Marlin, run Probes -------------------------
    static String runJvm(String probe, String input) throws Exception {
        final Path out = Path.of("/tmp/wd-classes");
        Files.createDirectories(out);
        // The PlantUML jar gives access to net.sourceforge.plantuml.* and
        // org.scilab.* (simageio/PortableImage/math probes). PRISTINE m2 jar
        // preferred: the patched jar STRIPS the classes covered by an overlay
        // (TeXFormula, MacroInfo...) and the JVM reference must be intact
        // upstream, like the CLI. Absent => only the pure-Math/Marlin probes
        // compile.
        String jar = ".cache/container-home/.m2/repository/net/sourceforge/plantuml/plantuml/1.2026.6/plantuml-1.2026.6.jar";
        if (!Files.exists(Path.of(jar))) jar = ".cache/build/plantuml-patched.jar";
        final String cp = Files.exists(Path.of(jar)) ? out + ":" + jar : out.toString();
        final List<String> jc = new ArrayList<>(List.of("javac", "-cp", cp, "-d", out.toString(),
                "src/main/java/org/plantumlwasm/probe/Probes.java"));
        addJava(jc, "src/main/java/org/plantumlwasm/shim/sun_java2d/marlin");
        addJava(jc, "target/generated-sources/upstream/org/plantumlwasm/shim/sun_java2d/marlin");
        run(jc, true);
        // stdout ONLY (no stderr merge: the "Picked up ..." env noise would skew the diff)
        // JVM reference = StrictMath (x86 intrinsics disabled): the math golden is
        // fdlibm, portable and reproducible everywhere (cf. GenRefs). The wasm ports fdlibm.
        return run(List.of("java",
                "-XX:+UnlockDiagnosticVMOptions",
                "-XX:DisableIntrinsic=_dsin,_dcos,_dtan,_dpow,_dlog,_dlog10,_dexp,_dtanh,_dcbrt",
                "-cp", cp, "org.plantumlwasm.probe.Probes", probe, input), false).trim();
    }

    static void addJava(List<String> cmd, String dir) throws Exception {
        Files.list(Path.of(dir)).filter(p -> p.toString().endsWith(".java"))
                .forEach(p -> cmd.add(p.toString()));
    }

    // ---- WASM: write the PROBE:.. source, render via wasmdbg --------------
    static String runWasm(String probe, String input) throws Exception {
        final Path puml = Path.of("/tmp/wd-probe.puml");
        Files.writeString(puml, "PROBE:" + probe + "\n" + input);
        final Path out = Path.of("/tmp/wd-probe.out");
        Files.deleteIfExists(out);
        run(List.of("third-party/wasmtime/wasmdbg", GenOurs.WASM,
                puml.toString(), "png", out.toString()), true);
        return Files.exists(out) ? Files.readString(out, StandardCharsets.UTF_8).trim() : "(no output)";
    }

    // ---- line-by-line diff -------------------------------------------------
    static void diff(String a, String b) {
        final String[] la = a.split("\n", -1), lb = b.split("\n", -1);
        final int n = Math.max(la.length, lb.length);
        for (int i = 0; i < n; i++) {
            final String x = i < la.length ? la[i] : "<absent>";
            final String y = i < lb.length ? lb[i] : "<absent>";
            if (!x.equals(y)) {
                System.out.println("=== FIRST DIVERGENCE line " + (i + 1) + " ===");
                System.out.println("  JVM : " + x);
                System.out.println("  WASM: " + y);
                return;
            }
        }
        System.out.println("=== IDENTICAL (" + n + " lines): no toolchain divergence ===");
    }

    static String run(List<String> cmd, boolean mergeErr) throws Exception {
        final Process p = new ProcessBuilder(cmd).redirectErrorStream(mergeErr).start();
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream is = p.getInputStream()) {
            final byte[] buf = new byte[8192]; int r;
            while ((r = is.read(buf)) != -1) bo.write(buf, 0, r);
        }
        p.waitFor();
        return bo.toString(StandardCharsets.UTF_8);
    }
}
