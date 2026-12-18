// PROVENANCE: our own harness. Category: GLUE (examples acceptance).
//
// Acceptance of the example hosts, run on your machine (not in the
// container: it drives node, make/cc, cargo and typst as installed):
//
//   java examples/Check.java          (from the repository root, any JDK >= 11)
//
//   1. the JS host (full API) renders a corpus case with the harness pins and
//      must be byte-identical to the CLI refs (make refs FAM=sequence-diagram,
//      FORMAT=svg and FORMAT=png);
//   2. the C, Rust and Typst hosts render their demo input, and the JS host
//      re-renders the same input: same wasm + same input must give the same
//      bytes on every host.
// A host whose tool is not installed is reported SKIP, not failed.
// Needs dist/full-redistributable/plantuml.wasm
// (make build CONFIG=configs/full-redistributable.properties).

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class Check {

    static final Path WORK = Path.of("target/examples-check");
    static final String WASM = "dist/full-redistributable/plantuml.wasm";
    static int failures = 0;

    public static void main(String[] args) throws Exception {
        if (!Files.exists(Path.of(WASM))) {
            System.err.println("error: " + WASM + " missing: make build CONFIG=configs/full-redistributable.properties");
            System.exit(2);
        }
        Files.createDirectories(WORK);
        boolean node = has("node", "--version");
        if (!node) {
            System.out.println("SKIP every host: node is not installed (the JS host is the reference of the others)");
            System.exit(0);
        }

        // 1. JS vs the CLI refs, with the harness pins.
        String kase = "sequence-diagram-001";
        Path src = Path.of("tests/corpus/sequence-diagram/" + kase + ".puml");
        String date = Files.readString(Path.of("tests/.test_date")).strip();
        String locale = Files.readString(Path.of("tests/.test_locale")).strip();
        for (String[] f : new String[][]{{"svg", "tests/refs/sequence-diagram/" + kase + ".svg"},
                {"png", "tests/refs/sequence-diagram/png/" + kase + ".png"}}) {
            Path ref = Path.of(f[1]);
            if (!Files.exists(ref)) { System.out.println("SKIP js " + kase + "." + f[0] + ": no ref (make refs FAM=sequence-diagram FORMAT=" + f[0] + ")"); continue; }
            Path out = WORK.resolve("js." + f[0]);
            jsRender(src, f[0], out, date, locale);
            compare("js    " + kase + "." + f[0] + " vs CLI ref", out, ref);
        }

        // 2. Every other host vs the JS host on its own demo input.
        if (has("make", "--version") && has("cc", "--version")) {
            if (!Files.exists(Path.of("third-party/wasmtime/src/current/include/wasmtime.h")))
                run(Path.of("."), "sh", "third-party/wasmtime/fetch-wasmtime.sh");
            run(Path.of("examples/c"), "make", "run");
            compareWithJs("c", "hello from C", Path.of("examples/c/demo.svg"));
        } else System.out.println("SKIP c: make or cc is not installed");

        if (has("cargo", "--version")) {
            run(Path.of("examples/rust"), "cargo", "run", "--release", "--quiet");
            compareWithJs("rust", "hello from Rust", Path.of("examples/rust/demo.svg"));
        } else System.out.println("SKIP rust: cargo is not installed");

        if (has("typst", "--version")) {
            Path typ = WORK.resolve("typst.typ");
            Files.writeString(typ, "#import \"/examples/typst/lib.typ\": render-puml\n"
                    + "#metadata(array(render-puml(\"" + demoSource("Typst").replace("\n", "\\n")
                    + "\", date: \"1970-01-01\", locale: \"en-US\"))) <bytes>\n");
            Path out = WORK.resolve("typst.svg");
            Files.write(out, bytesOf(capture("typst", "query", "--root", ".", typ.toString(), "<bytes>",
                    "--field", "value", "--one")));
            compareWithJs("typst", "hello from Typst", out);
        } else System.out.println("SKIP typst: typst is not installed");

        System.out.println(failures == 0 ? "[examples] all hosts consistent (js proven against the CLI refs)"
                : "[examples] FAILURE");
        System.exit(failures == 0 ? 0 : 1);
    }

    static String demoSource(String host) {
        return "@startuml\nAlice -> Bob : hello from " + host + "\n@enduml\n";
    }

    static void compareWithJs(String host, String message, Path hostOut) throws Exception {
        Path src = WORK.resolve(host + ".puml");
        Files.writeString(src, "@startuml\nAlice -> Bob : " + message + "\n@enduml\n");
        Path js = WORK.resolve(host + "-via-js.svg");
        jsRender(src, "svg", js, "1970-01-01", "en-US");
        compare(String.format("%-5s demo.svg vs js host", host), hostOut, js);
    }

    static void jsRender(Path src, String format, Path out, String date, String locale) throws Exception {
        String script = "import { readFile, writeFile } from 'node:fs/promises';\n"
                + "const { PlantUml } = await import('./examples/js/plantuml.mjs');\n"
                + "const [src, format, out, date, locale] = process.argv.slice(1);\n"
                + "const p = await PlantUml.load('" + WASM + "');\n"
                + "await writeFile(out, p.render(await readFile(src), { format, date, locale }));\n";
        run(Path.of("."), "node", "--input-type=module", "-e", script, src.toString(), format, out.toString(), date, locale);
    }

    static void compare(String label, Path ours, Path expected) throws Exception {
        boolean same = Files.exists(ours) && Arrays.equals(Files.readAllBytes(ours), Files.readAllBytes(expected));
        System.out.println((same ? "OK   " : "DIFF ") + label + (same ? " byte-identical" : ""));
        if (!same) failures++;
    }

    /** Typst prints the queried value as a JSON array of bytes. */
    static byte[] bytesOf(String json) {
        String body = json.strip().replaceAll("^\\[|]$", "");
        if (body.isBlank()) return new byte[0];
        String[] parts = body.split(",");
        byte[] b = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) b[i] = (byte) Integer.parseInt(parts[i].strip());
        return b;
    }

    static boolean has(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    static void run(Path dir, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            System.err.println(out);
            throw new IllegalStateException("failed: " + String.join(" ", List.of(cmd)) + " (in " + dir + ")");
        }
    }

    static String capture(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException("failed: " + String.join(" ", cmd));
        return out;
    }
}
