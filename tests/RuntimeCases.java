// PROVENANCE: our own harness. Category: GLUE (tests).
//
// The same wasm on several WebAssembly engines: every runtime pinned in the
// toolchain image (Dockerfile, /opt/wasm-runtimes) renders the same requests.
// Prints the exact version of every runtime tested.
//
//   make runtimes [WASM=dist/<name>/plantuml.wasm]          quick: 8 diagrams + 3 failures
//   make runtimes ALL=1 [WASM=...]                          every corpus case with a CLI ref
//
// Checks, per runtime:
//   - each diagram is byte-identical to the PlantUML CLI ref (the quick set
//     has one request per subsystem; ALL=1 takes every ref of tests/refs,
//     the exclusions of the .no-byte markers aside, so a few documented crash
//     parities stay different from the CLI: docs/divergences.md);
//   - each diagram is byte-identical to what wasmtime produced (the same
//     wasm and the same input must give the same bytes on every engine);
//   - each module failure returns 1 with its message (unknown format,
//     refused CLI action flag, malformed argument blob).
//
// Hosts (tests/runtimes/): one C host on the standard wasm C API (built for
// wasmtime and for wasmer), one on wasm3's API, Node's WebAssembly (V8) and
// Typst's plugin (wasmi). The native and Node hosts render a whole shard of
// requests with ONE instance (instance reuse is part of the test); Typst
// instantiates per document. A runtime missing from the image is a failure,
// not a skip: the image pins them all.

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RuntimeCases {

    static final Path RUNTIMES = Path.of(System.getenv().getOrDefault("WASM_RUNTIMES", "/opt/wasm-runtimes"));
    static final Path WORK = Path.of("target/runtimes");
    static final String WASM = System.getenv().getOrDefault("PLANTUML_WASM", "dist/full/plantuml.wasm");
    static final boolean ALL = "1".equals(System.getenv("ALL"));
    static final int JOBS = Integer.parseInt(System.getenv().getOrDefault("JOBS",
            String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors() - 2))));
    // The harness pins of every random source (examples/typst/lib.typ default).
    static final long[] SEEDS = {42, 420, 69, 7919, 31337, 1729, 8675309, 271828, 314159, 999983};
    // The images the corpus references, served like GenOurs does.
    static final String[][] IMAGES = {
            {"https://plantuml.com/logo3.png", "tests/assets/std/logo3.png"},
            {"https://plantuml.com/sourceforge.jpg", "tests/assets/std/sourceforge.png"},
    };

    /** The quick set: one request per subsystem (Java core, FreeType + zlib,
     *  OpenPDF, Graphviz, HarfBuzz complex text, JLaTeXMath, XeTeX). */
    static final String[][] QUICK = {
            {"sequence-diagram", "sequence-diagram-001", "svg"},
            {"sequence-diagram", "sequence-diagram-001", "png"},
            {"sequence-diagram", "sequence-diagram-001", "pdf"},
            {"class-diagram", "class-diagram-001", "svg"},
            {"class-diagram", "class-diagram-001", "png"},
            {"unicode", "unicode-015", "png"},
            {"math", "math-001", "svg"},
            {"math", "math-001", "latex"},
    };

    /** ref != null: a diagram; else the render must return 1 with `marker`. */
    record Request(String label, Path request, Path ref, String marker) {}

    /** What one runtime produced for one request: rc (-1 = trap) and bytes. */
    record Outcome(int rc, byte[] bytes) {}

    public static void main(String[] args) throws Exception {
        if (!Files.exists(Path.of(WASM))) fail(WASM + " missing: make build CONFIG=configs/full.properties");
        Files.createDirectories(WORK.resolve("req"));
        // Failures first: every later render reuses an instance that failed.
        List<Request> requests = failures();
        requests.addAll(ALL ? everyRef() : quick());
        long diagrams = requests.stream().filter(r -> r.ref() != null).count();
        System.out.println("[runtimes] " + WASM + ": " + diagrams + " diagram(s), "
                + (requests.size() - diagrams) + " failure case(s), " + JOBS + " job(s)");

        Map<String, String> versions = new java.util.LinkedHashMap<>();
        Map<String, List<Outcome>> outcomes = new java.util.LinkedHashMap<>();
        for (String name : List.of("wasmtime", "wasmer", "wasm3", "node", "typst")) {
            long t0 = System.nanoTime();
            String[] version = new String[1];
            List<Outcome> out = name.equals("typst") ? typst(requests, version) : nativeHost(name, requests, version);
            versions.put(name, version[0]);
            outcomes.put(name, out);
            System.out.printf("[runtimes] %s done in %d s%n", name, (System.nanoTime() - t0) / 1_000_000_000L);
        }

        int bad = 0;
        List<Outcome> base = outcomes.get("wasmtime");
        System.out.println();
        System.out.printf("| %-8s | %-32s | %-28s | %-24s | %-20s |%n", "runtime", "version",
                "identical to the CLI", "identical to wasmtime", "failures (return 1)");
        System.out.printf("| %s | %s | %s | %s | %s |%n", "-".repeat(8), "-".repeat(32), "-".repeat(28),
                "-".repeat(24), "-".repeat(20));
        Map<String, List<String>> notCli = new java.util.LinkedHashMap<>();
        for (var e : outcomes.entrySet()) {
            int cli = 0, same = 0, failOk = 0, failN = 0;
            List<String> diffs = new ArrayList<>(), problems = new ArrayList<>();
            for (int i = 0; i < requests.size(); i++) {
                Request r = requests.get(i);
                Outcome o = e.getValue().get(i);
                if (r.ref() == null) {
                    failN++;
                    if (o.rc() == 1 && new String(o.bytes(), StandardCharsets.UTF_8).contains(r.marker())) failOk++;
                    else problems.add(r.label() + " (rc " + o.rc() + ")");
                    continue;
                }
                if (o.rc() != 0) problems.add(r.label() + " (rc " + o.rc() + ")");
                if (o.rc() == 0 && Arrays.equals(o.bytes(), Files.readAllBytes(r.ref()))) cli++;
                else diffs.add(r.label());
                if (o.rc() == base.get(i).rc() && Arrays.equals(o.bytes(), base.get(i).bytes())) same++;
                else problems.add(r.label() + " (differs from wasmtime)");
            }
            notCli.put(e.getKey(), diffs);
            bad += problems.size();
            System.out.printf("| %-8s | %-32s | %-28s | %-24s | %-20s |%n", e.getKey(), versions.get(e.getKey()),
                    cli + "/" + diagrams, same + "/" + diagrams, failOk + "/" + failN);
            for (String p : problems) System.out.println("    PROBLEM " + e.getKey() + ": " + p);
        }
        // Differences from the CLI are acceptable only where they are the
        // reference host's own (the documented crash parities), on every engine.
        List<String> reference = notCli.get("typst");
        System.out.println();
        System.out.println("not identical to the CLI (same on every runtime, docs/divergences.md): "
                + (reference.isEmpty() ? "none" : String.join(", ", reference)));
        for (var e : notCli.entrySet())
            if (!e.getValue().equals(reference)) {
                bad++;
                System.out.println("    PROBLEM " + e.getKey() + " differs from the CLI on " + e.getValue());
            }
        if (!ALL && !reference.isEmpty()) bad++;    // the quick set has no crash parity
        System.out.println(bad == 0 ? "[runtimes] OK" : "[runtimes] FAILURE");
        System.exit(bad == 0 ? 0 : 1);
    }

    // ---------------------------------------------------------------- requests

    static List<Request> quick() throws IOException {
        List<Request> out = new ArrayList<>();
        for (String[] c : QUICK) {
            Path ref = ref(c[0], c[1], c[2]);
            if (!Files.exists(ref)) fail(ref + " missing: make refs FAM=" + c[0] + " FORMAT=" + c[2]);
            out.add(diagram(c[0], c[1], c[2], ref));
        }
        return out;
    }

    /** Every (case, format) with a CLI ref, minus the .no-byte exclusions. */
    static List<Request> everyRef() throws IOException {
        List<Request> out = new ArrayList<>();
        List<Path> fams;
        try (var s = Files.list(Path.of("tests/refs"))) { fams = s.filter(Files::isDirectory).sorted().toList(); }
        for (Path fam : fams) {
            String f = fam.getFileName().toString();
            java.util.Set<String> excluded = excludes(f);
            List<String[]> pairs = new ArrayList<>();   // {format, dir}
            pairs.add(new String[]{"svg", fam.toString()});
            try (var s = Files.list(fam)) {
                s.filter(Files::isDirectory).sorted().forEach(d -> pairs.add(new String[]{d.getFileName().toString(), d.toString()}));
            }
            for (String[] p : pairs) {
                List<Path> refs;
                try (var s = Files.list(Path.of(p[1]))) {
                    refs = s.filter(x -> x.getFileName().toString().endsWith("." + p[0])).sorted().toList();
                }
                for (Path ref : refs) {
                    String name = ref.getFileName().toString().replaceFirst("\\.[^.]+$", "");
                    if (excluded.contains(name) || !Files.exists(Path.of("tests/corpus", f, name + ".puml"))) continue;
                    out.add(diagram(f, name, p[0], ref));
                }
            }
        }
        return out;
    }

    static java.util.Set<String> excludes(String family) throws IOException {
        Path marker = Path.of("tests/corpus", family, ".no-byte");
        java.util.Set<String> out = new java.util.TreeSet<>();
        if (Files.isRegularFile(marker))
            for (String line : Files.readAllLines(marker))
                if (line.trim().startsWith("exclude: ")) out.add(line.trim().substring("exclude: ".length()).trim());
        return out;
    }

    static Path ref(String family, String name, String format) {
        return Path.of("tests/refs", family, format.equals("svg") ? "" : format, name + "." + format);
    }

    static Request diagram(String family, String name, String format, Path ref) throws IOException {
        String label = family + "/" + name + "." + format;
        Path req = WORK.resolve("req/" + label.replace('/', '_') + ".bin");
        Files.write(req, request(Files.readAllBytes(Path.of("tests/corpus", family, name + ".puml")), format,
                new byte[0], resources()));
        return new Request(label, req, ref, null);
    }

    /** Module failures: render must return 1 with the message. */
    static List<Request> failures() throws IOException {
        byte[] src = "@startuml\nAlice -> Bob\n@enduml\n".getBytes(StandardCharsets.UTF_8);
        byte[] malformed = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(Integer.MAX_VALUE).array();
        List<Request> out = new ArrayList<>();
        out.add(failure("unknown-format", request(src, "zorglub", new byte[0], new byte[0]),
                "unknown output format 'zorglub'"));
        out.add(failure("cli-action-flag", request(src, "svg", list("-version"), new byte[0]),
                "not supported"));
        out.add(failure("malformed-resources", request(src, "svg", new byte[0], malformed),
                "keymap count out of range"));
        return out;
    }

    static Request failure(String label, byte[] bytes, String marker) throws IOException {
        Path req = WORK.resolve("req/failure_" + label + ".bin");
        Files.write(req, bytes);
        return new Request("failure/" + label, req, null, marker);
    }

    /** The 9 lengths (u32 LE) then the 9 blobs: source, date, resources,
     *  fonts, seeds, locale, format, cli, env. */
    static byte[] request(byte[] source, String format, byte[] cli, byte[] resources) throws IOException {
        String date = Files.readString(Path.of("tests/.test_date")).strip();
        String locale = Files.readString(Path.of("tests/.test_locale")).strip();
        ByteBuffer seeds = ByteBuffer.allocate(4 + 8 * SEEDS.length).order(ByteOrder.LITTLE_ENDIAN);
        seeds.putInt(SEEDS.length);
        for (long s : SEEDS) seeds.putLong(s);
        byte[][] blobs = {source, utf8(date), resources, new byte[0], seeds.array(), utf8(locale),
                utf8(format), cli, new byte[0]};
        int total = 36;
        for (byte[] b : blobs) total += b.length;
        ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        for (byte[] b : blobs) out.putInt(b.length);
        for (byte[] b : blobs) out.put(b);
        return out.array();
    }

    static byte[] resources() throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.writeBytes(u32(IMAGES.length));
        for (String[] img : IMAGES) {
            byte[] k = utf8(img[0]), v = Files.readAllBytes(Path.of(img[1]));
            out.writeBytes(u32(k.length));
            out.writeBytes(k);
            out.writeBytes(u32(v.length));
            out.writeBytes(v);
        }
        return out.toByteArray();
    }

    static byte[] list(String... items) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.writeBytes(u32(items.length));
        for (String s : items) {
            out.writeBytes(u32(utf8(s).length));
            out.writeBytes(utf8(s));
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------- hosts

    static List<String> host(String name) throws Exception {
        Files.createDirectories(WORK);
        switch (name) {
            case "node": {
                Path node = RUNTIMES.resolve("node/bin/node");
                if (!Files.isExecutable(node)) fail(node + " missing: the toolchain image pins it (make image)");
                return List.of(node.toString(), "tests/runtimes/host.mjs");
            }
            case "wasm3": {
                Path src = RUNTIMES.resolve("wasm3/source");
                if (!Files.exists(src.resolve("wasm3.h"))) fail(src + " missing: the toolchain image pins it (make image)");
                Path exe = WORK.resolve("host-wasm3");
                List<String> cc = new ArrayList<>(List.of("cc", "-O2", "-w", "-I" + src, "-o", exe.toString(),
                        "tests/runtimes/host-wasm3.c"));
                try (var s = Files.list(src)) {
                    s.map(Path::toString).filter(p -> p.matches(".*/m3_[a-z_]+\\.c") && !p.contains("/m3_api_")).sorted().forEach(cc::add);
                }
                cc.add("-lm");
                run(cc);
                return List.of(exe.toString());
            }
            default: {      // wasmtime, wasmer: the standard wasm C API
                Path dir = RUNTIMES.resolve(name);
                Path lib = dir.resolve("lib/lib" + name + ".a");
                if (!Files.exists(lib)) fail(lib + " missing: the toolchain image pins it (make image)");
                Path exe = WORK.resolve("host-" + name);
                List<String> cc = new ArrayList<>(List.of("cc", "-O2"));
                if (name.equals("wasmtime")) cc.add("-DWASMTIME");
                cc.addAll(List.of("-I" + dir.resolve("include"), "-o", exe.toString(),
                        "tests/runtimes/host-wasm-c-api.c", lib.toString(), "-lm", "-lpthread", "-ldl", "-lrt"));
                run(cc);
                return List.of(exe.toString());
            }
        }
    }

    /** Native and Node hosts: JOBS shards, one instance per shard; a trap
     *  ends the instance, the shard resumes on a fresh one after it. */
    static List<Outcome> nativeHost(String name, List<Request> requests, String[] version) throws Exception {
        List<String> host = host(name);
        Path dir = WORK.resolve(name);
        Files.createDirectories(dir);
        Outcome[] out = new Outcome[requests.size()];
        int shards = Math.min(JOBS, requests.size());
        ExecutorService pool = Executors.newFixedThreadPool(shards);
        List<Future<String>> futures = new ArrayList<>();
        for (int s = 0; s < shards; s++) {
            final int shard = s;
            futures.add(pool.submit((Callable<String>) () -> {
                List<Integer> todo = new ArrayList<>();
                for (int i = shard; i < requests.size(); i += shards) todo.add(i);
                String v = null;
                while (!todo.isEmpty()) {
                    List<String> cmd = new ArrayList<>(host);
                    cmd.add(WASM);
                    Map<String, Integer> byOut = new HashMap<>();
                    for (int i : todo) {
                        Path o = dir.resolve(i + ".out");
                        Files.deleteIfExists(o);
                        cmd.add(requests.get(i).request().toString());
                        cmd.add(o.toString());
                        byOut.put(o.toString(), i);
                    }
                    Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
                    String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    p.waitFor();
                    Matcher m = Pattern.compile("^(version|rc (-?\\d+)|trap) (.+)$", Pattern.MULTILINE).matcher(stdout);
                    boolean progressed = false;
                    while (m.find()) {
                        if (m.group(1).equals("version")) { v = m.group(3); continue; }
                        Integer i = byOut.get(m.group(3));
                        if (i == null) continue;
                        out[i] = m.group(1).equals("trap") ? new Outcome(-1, new byte[0])
                                : new Outcome(Integer.parseInt(m.group(2)), Files.readAllBytes(Path.of(m.group(3))));
                        todo.remove(i);
                        progressed = true;
                    }
                    if (!progressed) {     // the host died before any request: report them all
                        for (int i : todo) out[i] = new Outcome(-2, new byte[0]);
                        System.err.println("[runtimes] " + name + " host failed:\n" + stdout);
                        break;
                    }
                }
                return v;
            }));
        }
        pool.shutdown();
        for (Future<String> f : futures) {
            String v = f.get();
            if (v != null) version[0] = v;
        }
        return Arrays.asList(out);
    }

    /** Typst: batches of 8 requests per document; a failing batch is replayed
     *  one request at a time, a failing request being Typst's error message
     *  (the module returned 1). */
    static List<Outcome> typst(List<Request> requests, String[] version) throws Exception {
        String v = run(List.of("typst", "--version")).strip().replaceFirst("^typst ", "").replaceFirst(" \\(.*\\)$", "");
        // Typst runs plugins on wasmi; the crate version is in the binary's paths.
        Matcher m = Pattern.compile("wasmi-(\\d+\\.\\d+\\.\\d+)").matcher(
                new String(Files.readAllBytes(which("typst")), StandardCharsets.ISO_8859_1));
        version[0] = v + (m.find() ? " (wasmi " + m.group(1) + ")" : "");
        Outcome[] out = new Outcome[requests.size()];
        ExecutorService pool = Executors.newFixedThreadPool(JOBS);
        List<Future<?>> futures = new ArrayList<>();
        for (int start = 0; start < requests.size(); start += 8) {
            final int from = start, to = Math.min(start + 8, requests.size());
            futures.add(pool.submit((Callable<Void>) () -> {
                List<Outcome> batch = typstQuery(requests.subList(from, to));
                if (batch != null) for (int i = from; i < to; i++) out[i] = batch.get(i - from);
                else for (int i = from; i < to; i++) {
                    List<Outcome> one = typstQuery(requests.subList(i, i + 1));
                    out[i] = one != null ? one.get(0) : new Outcome(1, typstError.get().getBytes(StandardCharsets.UTF_8));
                }
                return null;
            }));
        }
        pool.shutdown();
        for (Future<?> f : futures) f.get();
        return Arrays.asList(out);
    }

    static final ThreadLocal<String> typstError = new ThreadLocal<>();

    static List<Outcome> typstQuery(List<Request> batch) throws Exception {
        StringBuilder reqs = new StringBuilder();
        for (Request r : batch) reqs.append(reqs.length() == 0 ? "" : ",").append('/').append(r.request());
        Process p = new ProcessBuilder("typst", "eval", "--root", ".", "--input", "wasm=/" + WASM,
                "--input", "reqs=" + reqs, "--in", "tests/runtimes/host.typ", "query(<result>).map(it => it.value)").start();
        var err = new java.util.concurrent.CompletableFuture<String>();
        Thread t = new Thread(() -> {
            try { err.complete(new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8)); }
            catch (IOException e) { err.complete(e.toString()); }
        });
        t.start();
        String json = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int rc = p.waitFor();
        typstError.set(err.get());
        if (rc != 0) return null;
        // [[b,b,...],[b,...],...]: one inner array per request.
        List<Outcome> out = new ArrayList<>();
        String body = json.strip();
        body = body.substring(1, body.length() - 1).strip();
        Matcher m = Pattern.compile("\\[([^\\]]*)]").matcher(body);
        while (m.find()) out.add(new Outcome(0, bytesOf(m.group(1))));
        return out.size() == batch.size() ? out : null;
    }

    static byte[] bytesOf(String csv) {
        if (csv.isBlank()) return new byte[0];
        String[] parts = csv.split(",");
        byte[] b = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) b[i] = (byte) Integer.parseInt(parts[i].strip());
        return b;
    }

    // --------------------------------------------------------------- utilities

    static Path which(String exe) {
        for (String d : System.getenv("PATH").split(":")) {
            Path p = Path.of(d, exe);
            if (Files.isExecutable(p)) return p;
        }
        throw new IllegalStateException(exe + " not on PATH");
    }

    static byte[] u32(int v) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array();
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static String run(List<String> cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) fail("failed: " + String.join(" ", cmd));
        return out;
    }

    static void fail(String msg) {
        System.err.println("error: " + msg);
        System.exit(2);
    }
}
