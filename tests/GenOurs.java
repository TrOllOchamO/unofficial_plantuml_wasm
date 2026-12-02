// PROVENANCE: in-house tool. Category: HARNESS. Source-launch: `java tests/GenOurs.java
// [type]`. Reused in process by tests/MeasureAll.java (render() method).
//
// Generates OUR SVGs (wasm + typst) for a corpus. For each tests/corpus/<type>/
// *.puml:
//   1. writes a throwaway .typ calling render-puml(read(puml), date/locale/images)
//      then image(_, format:"svg"); typst embeds our SVG bytes as base64;
//   2. `typst compile --root .` -> wrapped SVG;
//   3. re-extraction of our bytes via the base64 payload -> flat SVG.
// Format != svg: render-puml returns RAW bytes extracted via `typst eval`
// (metadata = array of bytes -> bytes rebuilt here).
//
// Env: FORMAT (svg default), IMAGES (0/1), PER_ENTRY_TIMEOUT (60 s), JOBS
// (parallel workers, default cores-2), BATCH (renders per typst process,
// default 8). Pinned date tests/.test_date, locale tests/.test_locale
// (gen_refs parity). Output: tests/ours/<type>[/<format>]/<name>.<ext>.
//
// Parallelism: measured ~1.16 s of FIXED cost per typst process (startup +
// wasm module load) vs ~0.67 s per MARGINAL render in the same process,
// hence the batch of BATCH renders per invocation (a single document, one
// <b> metadata per render, `typst eval` returns them all), spread over
// JOBS workers. A failed batch (trap/timeout: the whole document aborts)
// is REPLAYED entry by entry to keep the fine-grained classification.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GenOurs {

    /** The wasm under test: the configs/full.properties build unless PLANTUML_WASM names
     *  another one. Passed to examples/typst/lib.typ as the plantuml-wasm input. */
    static final String WASM = System.getenv().getOrDefault("PLANTUML_WASM", "dist/full/plantuml.wasm");
    static final String WASM_INPUT = "plantuml-wasm=/" + WASM;

    /** Counters of one run (per corpus). */
    public static final class Result {
        public int n, ok, traps, other;
        public final List<String> trapNames = new ArrayList<>();
    }

    static final Pattern B64_SVG = Pattern.compile("data:image/svg\\+xml;base64,([A-Za-z0-9+/=]+)");
    static final Pattern INT = Pattern.compile("-?\\d+");
    // Bare "plugin" used to match ANY stderr mentioning the word (e.g. a
    // timeout while a plugin message is on screen) and misclassify it as a
    // trap; only typst's actual trap phrasings count.
    static final Pattern TRAP = Pattern.compile("panic|unreachable|trap|plugin (?:panicked|errored)", Pattern.CASE_INSENSITIVE);

    // Standard image map of the feature.embed.images axis (identical to the
    // gallery_common.typ ref): <img:KEY> keys (plantuml.com URLs) -> PNGs
    // staged under tests/assets/std/. Enabled via IMAGES=1.
    static final String IMAGES_MAP = "(\n"
            + "    \"https://plantuml.com/logo3.png\":       read(\"/tests/assets/std/logo3.png\", encoding: none),\n"
            + "    \"https://plantuml.com/sourceforge.jpg\":  read(\"/tests/assets/std/sourceforge.png\", encoding: none),\n"
            + "  )";

    public static void main(String[] args) throws Exception {
        String type = args.length > 0 ? args[0] : "sequence-diagram";
        String format = System.getenv().getOrDefault("FORMAT", "svg");
        boolean images = "1".equals(System.getenv().getOrDefault("IMAGES", "0"));
        int timeout = Integer.parseInt(System.getenv().getOrDefault("PER_ENTRY_TIMEOUT", "60"));
        Result r = render(type, format, images, timeout);
        System.err.println("[gen_ours] " + r.ok + "/" + r.n + " rendered, " + r.traps
                + " traps, " + r.other + " other failures -> tests/ours/" + type
                + ("svg".equals(format) ? "" : "/" + format) + "/");
        if (!r.trapNames.isEmpty()) {
            System.err.println("[gen_ours] traps:");
            for (String t : r.trapNames) System.err.println("  - " + t);
        }
    }

    /** Renders SEVERAL families sharing a single pool: the batches of all
     *  families feed the same queue, which removes the per-family tails of
     *  the sequential mode (small families never filled all workers, and
     *  each family paid its own end of queue).
     *  timeoutFor: per-entry timeout, per family (gantt slower). */
    public static java.util.Map<String, Result> renderMany(List<String> types, String format,
            boolean images, java.util.function.ToIntFunction<String> timeoutFor)
            throws IOException, InterruptedException {
        if (!Files.exists(Path.of(WASM)))
            throw new IOException(WASM + " missing; build first (make build CONFIG=configs/full.properties)");
        int jobs = Integer.parseInt(System.getenv().getOrDefault("JOBS",
                String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors() - 2))));
        int batch = Integer.parseInt(System.getenv().getOrDefault("BATCH", "8"));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(jobs);
        var results = new java.util.concurrent.ConcurrentHashMap<String, Result>();
        var futures = new ArrayList<java.util.concurrent.Future<?>>();
        for (String type : types) {
            Path corpus = Path.of("tests/corpus", type);
            if (!Files.isDirectory(corpus)) continue;
            String ext = switch (format) { case "svg" -> "svg"; case "atxt" -> "atxt"; case "utxt" -> "utxt"; default -> format; };
            Path outDir = "svg".equals(format) ? Path.of("tests/ours", type) : Path.of("tests/ours", type, format);
            Path work = outDir.resolve(".work");
            Files.createDirectories(work);
            String testDate = readTrim(Path.of("tests/.test_date"), "");
            String testLocale = readTrim(Path.of("tests/.test_locale"), "en-US");
            String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
            String locArg = "\"" + (testLocale.isEmpty() ? "en-US" : testLocale) + "\"";
            String imagesArg = images ? IMAGES_MAP : "(:)";
            int timeoutSec = timeoutFor.applyAsInt(type);
            List<Path> pumls = new ArrayList<>();
            try (var s = Files.newDirectoryStream(corpus, "*.puml")) { s.forEach(pumls::add); }
            pumls.sort(java.util.Comparator.comparing(Path::toString));
            Result fam = new Result();
            fam.n = pumls.size();
            results.put(type, fam);
            for (int i = 0; i < pumls.size(); i += batch) {
                List<Path> lot = pumls.subList(i, Math.min(i + batch, pumls.size()));
                futures.add(pool.submit(() -> {
                    Result lr = renderLot(lot, type, format, ext, outDir, work,
                            dateArg, locArg, imagesArg, timeoutSec);
                    synchronized (fam) {
                        fam.ok += lr.ok; fam.traps += lr.traps; fam.other += lr.other;
                        fam.trapNames.addAll(lr.trapNames);
                    }
                    return null;
                }));
            }
        }
        pool.shutdown();
        for (var f : futures) {
            try { f.get(); }
            catch (java.util.concurrent.ExecutionException e) { throw new IOException(e.getCause()); }
        }
        return results;
    }

    /** Renders the whole <type> corpus at the given format. Idempotent (overwrites outputs). */
    public static Result render(String type, String format, boolean images, int timeoutSec)
            throws IOException, InterruptedException {
        if (!Files.exists(Path.of(WASM)))
            throw new IOException(WASM + " missing; build first (make build CONFIG=configs/full.properties)");
        Path corpus = Path.of("tests/corpus", type);
        if (!Files.isDirectory(corpus)) throw new IOException("corpus not found: " + corpus);

        String ext = switch (format) { case "svg" -> "svg"; case "atxt" -> "atxt"; case "utxt" -> "utxt"; default -> format; };
        Path outDir = "svg".equals(format) ? Path.of("tests/ours", type) : Path.of("tests/ours", type, format);
        Path work = outDir.resolve(".work");
        Files.createDirectories(outDir);
        Files.createDirectories(work);

        String testDate = readTrim(Path.of("tests/.test_date"), "");
        String testLocale = readTrim(Path.of("tests/.test_locale"), "en-US");
        String dateArg = "\"" + (testDate.isEmpty() ? "1970-01-01" : testDate) + "\"";
        String locArg = "\"" + (testLocale.isEmpty() ? "en-US" : testLocale) + "\"";
        String imagesArg = images ? IMAGES_MAP : "(:)";

        List<Path> pumls = new ArrayList<>();
        try (var s = Files.newDirectoryStream(corpus, "*.puml")) { s.forEach(pumls::add); }
        pumls.sort(java.util.Comparator.comparing(Path::toString));

        Result r = new Result();
        r.n = pumls.size();
        int jobs = Integer.parseInt(System.getenv().getOrDefault("JOBS",
                String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors() - 2))));
        int batch = Integer.parseInt(System.getenv().getOrDefault("BATCH", "8"));

        List<List<Path>> lots = new ArrayList<>();
        for (int i = 0; i < pumls.size(); i += batch)
            lots.add(pumls.subList(i, Math.min(i + batch, pumls.size())));

        var pool = java.util.concurrent.Executors.newFixedThreadPool(jobs);
        var futures = new ArrayList<java.util.concurrent.Future<Result>>();
        for (List<Path> lot : lots)
            futures.add(pool.submit(() -> renderLot(lot, type, format, ext, outDir, work,
                    dateArg, locArg, imagesArg, timeoutSec)));
        pool.shutdown();
        for (var f : futures) {
            try {
                Result lr = f.get();
                r.ok += lr.ok; r.traps += lr.traps; r.other += lr.other;
                r.trapNames.addAll(lr.trapNames);
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IOException(e.getCause());
            }
        }
        return r;
    }

    /** One batch = one typst document, one <b> metadata per entry
     *  (self-describing byte stream: [name len][name bytes][data len][data
     *  bytes]), a single `typst eval` invocation. On failure -> replay
     *  entry by entry. */
    static Result renderLot(List<Path> lot, String type, String format, String ext,
            Path outDir, Path work, String dateArg, String locArg, String imagesArg,
            int timeoutSec) throws IOException, InterruptedException {
        Result r = new Result();
        String lotName = lot.get(0).getFileName().toString().replace(".puml", "");
        StringBuilder typSrc = new StringBuilder("#import \"/examples/typst/lib.typ\": render-puml\n");
        for (Path puml : lot) {
            String name = puml.getFileName().toString().replace(".puml", "");
            String fmtArg = "svg".equals(format) ? "" : ", format: \"" + format + "\"";
            typSrc.append("#let d-").append(sanitize(name))
                  .append(" = array(render-puml(read(\"/tests/corpus/").append(type).append("/")
                  .append(name).append(".puml\"), date: ").append(dateArg)
                  .append(", locale: ").append(locArg).append(", resources: ").append(imagesArg)
                  .append(fmtArg).append("))\n")
                  .append("#metadata((bytes(\"").append(name).append("\").len(), ..array(bytes(\"")
                  .append(name).append("\")), d-").append(sanitize(name)).append(".len(), ..d-")
                  .append(sanitize(name)).append(")) <b>\n");
        }
        Path typ = work.resolve(lotName + ".lot.typ");
        Files.writeString(typ, typSrc.toString());
        Proc p = run(timeoutSec * lot.size(), List.of("typst", "eval", "--root", ".", "--input", WASM_INPUT,
                "--font-path", "tests/fonts", "--in", typ.toString(), "query(<b>).map(it => it.value)"));
        if (p.ok && decodeLot(p.stdout, lot, outDir, ext, r)) return r;

        // Sequential fallback: fine-grained per-entry classification.
        Result seq = new Result();
        for (Path puml : lot) renderOne(puml, type, format, ext, outDir, work,
                dateArg, locArg, imagesArg, timeoutSec, seq);
        return seq;
    }

    static String sanitize(String name) { return name.replaceAll("[^A-Za-z0-9]", "-"); }

    /** Decodes the `typst eval` JSON of the <b> values (all integers, in order) along the
     *  batch's self-describing stream. True if EVERY entry of the batch
     *  produced its bytes (else the batch is replayed sequentially). */
    static boolean decodeLot(String json, List<Path> lot, Path outDir, String ext, Result r)
            throws IOException {
        List<Long> ints = new ArrayList<>();
        Matcher m = INT.matcher(json);
        while (m.find()) ints.add(Long.parseLong(m.group()));
        int pos = 0, done = 0;
        try {
            for (Path puml : lot) {
                int nameLen = (int) (long) ints.get(pos++);
                byte[] nameB = new byte[nameLen];
                for (int i = 0; i < nameLen; i++) nameB[i] = (byte) (long) ints.get(pos++);
                String name = new String(nameB, StandardCharsets.UTF_8);
                int dataLen = (int) (long) ints.get(pos++);
                byte[] data = new byte[dataLen];
                for (int i = 0; i < dataLen; i++) data[i] = (byte) (long) ints.get(pos++);
                if (!name.equals(puml.getFileName().toString().replace(".puml", "")) || dataLen == 0)
                    return false;
                Files.write(outDir.resolve(name + "." + ext), data);
                done++;
            }
        } catch (IndexOutOfBoundsException e) {
            return false;
        }
        if (done == lot.size()) { r.ok += done; return true; }
        return false;
    }

    /** Historical sequential path (one entry, one process); serves as the
     *  batch fallback and keeps the per-entry trap/timeout classification. */
    static void renderOne(Path puml, String type, String format, String ext, Path outDir,
            Path work, String dateArg, String locArg, String imagesArg, int timeoutSec,
            Result r) throws IOException, InterruptedException {
        String name = puml.getFileName().toString();
        name = name.substring(0, name.length() - ".puml".length());
        Path typ = work.resolve(name + ".typ");
        Path out = outDir.resolve(name + "." + ext);
        Files.deleteIfExists(out);

        String rel = "/" + type;
        if ("svg".equals(format)) {
            Path wrapped = work.resolve(name + ".wrapped.svg");
            Files.deleteIfExists(wrapped);
            Files.writeString(typ,
                    "#import \"/examples/typst/lib.typ\": render-puml\n"
                  + "#set page(margin: 0pt, width: auto, height: auto)\n"
                  + "#let src = read(\"/tests/corpus" + rel + "/" + name + ".puml\")\n"
                  + "#image(render-puml(src, date: " + dateArg + ", locale: " + locArg
                  + ", resources: " + imagesArg + "), format: \"svg\")\n");
            Proc p = run(timeoutSec, List.of("typst", "compile", "--font-path", "tests/fonts",
                    "--root", ".", "--input", WASM_INPUT, typ.toString(), wrapped.toString()));
            if (p.ok && decodeSvg(wrapped, out)) r.ok++;
            else classifyFail(p, name, r);
        } else {
            Files.writeString(typ,
                    "#import \"/examples/typst/lib.typ\": render-puml\n"
                  + "#let src = read(\"/tests/corpus" + rel + "/" + name + ".puml\")\n"
                  + "#metadata(array(render-puml(src, date: " + dateArg + ", locale: " + locArg
                  + ", resources: " + imagesArg + ", format: \"" + format + "\"))) <bytes>\n");
            Proc p = run(timeoutSec, List.of("typst", "eval", "--root", ".", "--input", WASM_INPUT,
                    "--in", typ.toString(), "query(<bytes>).map(it => it.value)"));
            if (p.ok && decodeBytes(p.stdout, out)) r.ok++;
            else classifyFail(p, name, r);
        }
    }

    /** Decodes the flat SVG from the base64 payload of the typst-wrapped SVG. */
    static boolean decodeSvg(Path wrapped, Path out) throws IOException {
        if (!Files.exists(wrapped)) return false;
        Matcher m = B64_SVG.matcher(Files.readString(wrapped));
        if (!m.find()) return false;
        byte[] svg = Base64.getDecoder().decode(m.group(1));
        if (svg.length == 0) return false;
        Files.write(out, svg);
        return true;
    }

    /** Rebuilds the binary/text file from the `typst eval` JSON (array of
     *  bytes; all integers of the document = the bytes, in order). */
    static boolean decodeBytes(String json, Path out) throws IOException {
        Matcher m = INT.matcher(json);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        while (m.find()) bos.write(Integer.parseInt(m.group()) & 0xFF);
        if (bos.size() == 0) return false;
        Files.write(out, bos.toByteArray());
        return true;
    }

    static void classifyFail(Proc p, String name, Result r) {
        if (TRAP.matcher(p.stderr).find()) { r.traps++; r.trapNames.add(name); System.err.println("[gen_ours] TRAP " + name); }
        else { r.other++; System.err.println("[gen_ours] " + (p.timedOut ? "TIMEOUT " : "FAIL ") + name); }
    }

    record Proc(boolean ok, boolean timedOut, String stdout, String stderr) {}

    /** Runs a command with a timeout (s). ok = exit 0 within the deadline. */
    static Proc run(int timeoutSec, List<String> cmd) throws IOException, InterruptedException {
        Process proc = new ProcessBuilder(cmd).redirectErrorStream(false).start();
        var outF = readAsync(proc.getInputStream());
        var errF = readAsync(proc.getErrorStream());
        boolean finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS);
        boolean timedOut = false;
        if (!finished) { proc.destroyForcibly(); proc.waitFor(); timedOut = true; }
        String out = outF.join(), err = errF.join();
        boolean ok = finished && proc.exitValue() == 0;
        return new Proc(ok, timedOut, out, err);
    }

    static java.util.concurrent.CompletableFuture<String> readAsync(java.io.InputStream in) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try { return new String(in.readAllBytes(), StandardCharsets.UTF_8); }
            catch (IOException e) { return ""; }
        });
    }

    static String readTrim(Path p, String def) throws IOException {
        if (!Files.exists(p)) return def;
        String s = Files.readString(p).trim();
        return s.isEmpty() ? def : s;
    }
}
