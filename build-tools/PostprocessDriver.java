// PROVENANCE: home-grown tool. Category: GLUE (build). Source-launch from the
// project root: `java build-tools/PostprocessDriver.java <out.wasm>`. Orchestrates emsdk's
// Binaryen tools (wasm-merge/wasm-dis/wasm-as, "free") + the STRUCTURED
// surgery build-tools/WatSurgery.java (s-expr tree transformations); the
// only external binaries are emsdk's Binaryen. Env: MEM_MIN_PAGES (512), RELEASE (1 = no
// name-section), WASM_MERGE (path; also locates wasm-dis/wasm-as).
// Behavior validated by the RENDER (byte identity vs the CLI).
// Also writes the inventory of what the binary actually contains, read by
// build-tools/LicenseReport.java: target/linked-components.txt (merged C
// modules, embedded resource modules) and target/linked-functions.txt (the
// TeaVM function names, i.e. the Java code that survived tree-shaking).

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class PostprocessDriver {

    static final String IN = "target/webapp/plantuml";
    static String OUT;
    static final String COMPONENTS = "target/linked-components.txt", FUNCTIONS = "target/linked-functions.txt";
    static final String WAT = "tmp_postprocess.wat";
    static final String MERGED = "tmp_postprocess_merged.wasm";
    static final String RES_WASM = "tmp_postprocess_resources.wasm";
    static final String FT = "third-party/freetype/freetype-emcc.wasm", GV = "third-party/graphviz/graphviz-emcc.wasm";
    static final String JPEG = "third-party/libjpeg/libjpeg-emcc.wasm", ZLIB = "third-party/zlib/zlib-emcc.wasm", BROTLI = "third-party/brotli/brotli-emcc.wasm";
    static final String HB = "third-party/harfbuzz/harfbuzz-emcc.wasm";
    static final String XETEX = "third-party/xetex/xetex-bridge.wasm";

    public static void main(String[] args) throws IOException, InterruptedException {
        // m0 (TeaVM heap) initial floor. TeaVM declares only ~13 MiB (static
        // data), m0 grows on demand up to ~1.1 GiB. 512 pages (32 MiB) gives a
        // small heap headroom above the static data; a bigger floor is pure
        // committed baseline for small documents (heavy docs grow past it
        // regardless, so their ramp is unchanged). MEM_MIN_PAGES overrides.
        int memMinPages = Integer.parseInt(System.getenv().getOrDefault("MEM_MIN_PAGES", "512"));
        if (args.length != 1) { System.err.println("usage: PostprocessDriver <out.wasm>"); System.exit(2); }
        OUT = args[0];
        String rel = System.getenv().getOrDefault("RELEASE", "");
        boolean release = rel.equals("1") || rel.equals("true");
        String wasmMerge = resolveWasmMerge();
        String wasmDis = binaryen("wasm-dis", wasmMerge), wasmAs = binaryen("wasm-as", wasmMerge);
        if (!Files.exists(Path.of(IN))) { System.err.println("error: " + IN + " not found; run 'mvn -o package' first"); System.exit(1); }

        String srcWasm = IN;
        boolean needFt = false, needGv = false, needJpeg = false, needZlib = false, needBrotli = false, needHb = false, needXetex = false;

        // Candidate .res.bin: embed/ then shim/font/. Each group merges the
        // GENERATED folder (target/) and its src/ counterpart (hand-written
        // assets, e.g. LogoData) and sorts by FILE NAME: the merge order (hence
        // the m6+ numbering) stays the pre-move one.
        String gen = "target/generated-sources/wasm/org/plantumlwasm";
        List<Path> allBins = new ArrayList<>();
        for (String pkg : new String[]{"embed", "shim/font"}) {
            List<Path> here = new ArrayList<>();
            for (String root : new String[]{gen, "src/main/java/org/plantumlwasm"}) {
                Path dir = Path.of(root, pkg);
                if (!Files.isDirectory(dir)) continue;
                try (var s = Files.newDirectoryStream(dir, "*.res.bin")) { s.forEach(here::add); }
            }
            here.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
            allBins.addAll(here);
        }
        List<Path> activeBins = new ArrayList<>();

        // Detection: which modules/bridges the TeaVM wasm actually imports. wasm-dis
        // emits `(import "graphviz" …)` / `(import "bridge" "res_X" …)`; we grep in
        // STREAMING mode (dis → scratch file, line-by-line read) to avoid
        // capturing ~400 MB in memory.
        java.util.TreeSet<String> funcNames = new java.util.TreeSet<>();
        {
            execToFile(List.of(wasmDis, "-all", IN), WAT);
            java.util.Set<String> mods = new java.util.HashSet<>(), resSt = new java.util.HashSet<>(),
                    bridges = new java.util.HashSet<>();
            Pattern impPat = Pattern.compile("\\(import \"([^\"]+)\" \"([^\"]+)\"");
            Pattern funcPat = Pattern.compile("^\\s*\\(func \\$(\\S+)");
            try (var br = Files.newBufferedReader(Path.of(WAT), java.nio.charset.StandardCharsets.UTF_8)) {
                String line;
                while ((line = br.readLine()) != null) {
                    var m = impPat.matcher(line);
                    if (m.find()) {
                        mods.add(m.group(1));
                        if (m.group(1).equals("bridge")) bridges.add(m.group(2));
                        if (m.group(1).equals("bridge") && m.group(2).startsWith("res_")) resSt.add(m.group(2).substring(4));
                        continue;
                    }
                    var f = funcPat.matcher(line);
                    if (f.find()) funcNames.add(f.group(1));
                }
            }
            Files.deleteIfExists(Path.of(WAT));
            if (Files.exists(Path.of(FT)) && mods.contains("freetype")) needFt = true;
            // WatSurgery binds the ft_in/ft_out bridges to memory 1, which is
            // FreeType's only when it is merged.
            if (!needFt && (bridges.contains("ft_in") || bridges.contains("ft_out"))) {
                System.err.println("error: the TeaVM wasm uses the ft_in/ft_out bridges but does not import freetype");
                System.exit(1);
            }
            if (Files.exists(Path.of(GV)) && mods.contains("graphviz")) needGv = true;
            if (Files.exists(Path.of(JPEG)) && mods.contains("libjpeg")) needJpeg = true;
            if (Files.exists(Path.of(ZLIB)) && mods.contains("zlib")) needZlib = true;
            if (Files.exists(Path.of(BROTLI)) && mods.contains("brotli")) needBrotli = true;
            if (Files.exists(Path.of(HB)) && mods.contains("harfbuzz")) needHb = true;
            if (Files.exists(Path.of(XETEX)) && mods.contains("xetex")) needXetex = true;
            for (Path b : allBins) if (resSt.contains(stem(b))) activeBins.add(b);
        }
        boolean needRes = !activeBins.isEmpty();

        // Inventory for the license report (what the binary contains, not
        // what the configuration asked for).
        List<String> inv = new ArrayList<>();
        inv.add("# generated by build-tools/PostprocessDriver.java for " + OUT);
        if (needFt) inv.add("module freetype");
        if (needGv) inv.add("module graphviz");
        if (needJpeg) inv.add("module libjpeg");
        if (needZlib) inv.add("module zlib");
        if (needBrotli) inv.add("module brotli");
        if (needHb) inv.add("module harfbuzz");
        if (needXetex) inv.add("module xetex");
        for (Path b : activeBins) inv.add("res " + stem(b));
        inv.add("functions " + funcNames.size());
        Files.createDirectories(Path.of(COMPONENTS).getParent());
        Files.write(Path.of(COMPONENTS), inv);
        Files.write(Path.of(FUNCTIONS), funcNames);
        if (funcNames.size() < 1000) {
            System.err.println("error: the TeaVM wasm carries no function names (" + funcNames.size()
                    + "): the license report cannot tell which Java code is linked");
            System.exit(1);
        }

        // assemble one wasm data module per active .res.bin (trivial WAT → wasm-as)
        List<String> resWasms = new ArrayList<>(), resStems = new ArrayList<>();
        if (needRes) {
            System.out.println("[postprocess] resources: " + activeBins.size() + " data module(s) (raw bytes)");
            // CONTENT-keyed cache (.cache/build/res-cache/<stem>-<sha12>.wasm):
            // these modules are pure functions of their .res.bin, yet every
            // build paid ~24 JVMs (GenResourcesModule) + 24 wasm-as (~11 s)
            // for unchanged bytes. A different hash purges the old file of the
            // same stem (no accumulation).
            Path cacheDir = Path.of(".cache/build/res-cache");
            Files.createDirectories(cacheDir);
            for (Path b : activeBins) {
                String st = stem(b);
                String h = sha12(b);
                Path cached = cacheDir.resolve(st + "-" + h + ".wasm");
                if (!Files.exists(cached)) {
                    try (var s = Files.newDirectoryStream(cacheDir, st + "-*.wasm")) {
                        for (Path old : s) Files.deleteIfExists(old);
                    }
                    String wat = cached + ".wat";
                    exec(List.of("java", "build-tools/GenResourcesModule.java", wat, b.toString()));
                    exec(List.of(wasmAs, "-all", wat, "-o", cached.toString()));
                    Files.deleteIfExists(Path.of(wat));
                }
                resWasms.add(cached.toString()); resStems.add(st);
            }
        }

        // --- 0. Multi-memory MERGE (the order pins the memory indices) ---
        int memIdx = 0, gvMem = 2, jpegMem = 3, zlibMem = 4, brotliMem = 5, hbMem = 6, texMem = 7;
        StringBuilder resMems = new StringBuilder();
        if (wasmMerge != null) {
            List<String> merge = new ArrayList<>(List.of(wasmMerge, "-g", "--all-features", "--skip-export-conflicts", IN, "plantuml"));
            String layout = "plantuml=m0";
            if (needFt)    { merge.add(FT); merge.add("freetype"); memIdx = 1; layout += ", freetype=m1"; }
            if (needGv)    { merge.add(GV); merge.add("graphviz"); gvMem = ++memIdx; layout += ", graphviz=m" + gvMem; }
            if (needJpeg)  { merge.add(JPEG); merge.add("libjpeg"); jpegMem = ++memIdx; layout += ", libjpeg=m" + jpegMem; }
            if (needZlib)  { merge.add(ZLIB); merge.add("zlib"); zlibMem = ++memIdx; layout += ", zlib=m" + zlibMem; }
            if (needBrotli){ merge.add(BROTLI); merge.add("brotli"); brotliMem = ++memIdx; layout += ", brotli=m" + brotliMem; }
            if (needHb)    { merge.add(HB); merge.add("harfbuzz"); hbMem = ++memIdx; layout += ", harfbuzz=m" + hbMem; }
            if (needXetex) { merge.add(XETEX); merge.add("xetex"); texMem = ++memIdx; layout += ", xetex=m" + texMem; }
            if (needRes) {
                for (int j = 0; j < resWasms.size(); j++) {
                    String st = resStems.get(j);
                    merge.add(resWasms.get(j)); merge.add("res_" + st);
                    memIdx++;
                    resMems.append("res_").append(st).append("=").append(memIdx).append(",");
                    layout += ", res_" + st + "=m" + memIdx;
                }
            }
            if (merge.size() > 6) {   // more than [merge, -g, --all-features, --skip, IN, plantuml]
                System.out.println("[postprocess] 0/4 wasm-merge (" + layout + ")");
                merge.add("-o"); merge.add(MERGED);
                exec(merge);
                srcWasm = MERGED;
            } else System.err.println("[postprocess] 0/4 wasm-merge SKIPPED (no external module to merge)");
        } else {
            System.err.println("[postprocess] 0/4 wasm-merge SKIPPED (wasm-merge absent) → pure-TeaVM build.");
        }

        System.out.println("[postprocess] 1/4 wasm-dis -all " + srcWasm + " → WAT (folded)");
        execToFile(List.of(wasmDis, "-all", srcWasm), WAT);

        System.out.println("[postprocess] 2/4 WatSurgery (no-op stubs + memory.copy bridges + inline globals + memory bump)");
        String mems = "in=" + gvMem + ",out=" + gvMem + ",jpeg_in=" + jpegMem + ",jpeg_out=" + jpegMem
            + ",zlib_in=" + zlibMem + ",zlib_out=" + zlibMem + ",brotli_in=" + brotliMem + ",brotli_out=" + brotliMem
            + ",hb_in=" + hbMem + ",hb_out=" + hbMem
            + ",tex_in=" + texMem + ",tex_out=" + texMem;
        String rmems = resMems.length() > 0 ? resMems.substring(0, resMems.length() - 1) : "";
        if (!rmems.isEmpty()) mems += "," + rmems;
        exec(List.of("java", "-Xmx4g", "build-tools/WatSurgery.java", WAT, WAT, "--mems", mems, "--mem-min", String.valueOf(memMinPages)));

        // sanity: the operated WAT must only contain typst_env imports.
        sanityImports(WAT);

        System.out.println("[postprocess] 3/4 wasm-as -all" + (release ? "" : " -g") + " → " + OUT);
        List<String> as = new ArrayList<>(List.of(wasmAs, "-all"));
        if (!release) as.add("-g");                          // outside RELEASE: keep the name-section (debug)
        // Assembled next to OUT and moved over it only when the bytes differ:
        // an identical rebuild keeps the file's date, so what depends on the
        // wasm (rendered outputs, the gallery) is not redone for nothing.
        Path out = Path.of(OUT), fresh = Path.of(OUT + ".new");
        as.addAll(List.of(WAT, "-o", fresh.toString()));
        exec(as);                                            // wasm-as validates on load
        if (Files.exists(out) && java.util.Arrays.equals(Files.readAllBytes(out), Files.readAllBytes(fresh))) {
            Files.delete(fresh);
            System.out.println("[postprocess] same bytes as the previous " + OUT + ": kept as is");
        } else {
            Files.move(fresh, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        System.out.println("[postprocess] 4/4 cleanup");
        if (System.getenv("KEEP") == null) {
            Files.deleteIfExists(Path.of(WAT));
            Files.deleteIfExists(Path.of(MERGED));
            // resWasms = res-cache/ cache entries: kept between builds.
        }

        System.out.println("[postprocess] OK: " + OUT + " (" + (Files.size(Path.of(OUT)) / 1048576) + " MB)"
            + (release ? ", RELEASE (no name-section)" : ", with name-section") + ", typst_env-only imports, validated.");
    }

    static String sha12(Path b) throws IOException {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(Files.readAllBytes(b));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) hex.append(String.format("%02x", d[i]));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String stem(Path b) { String n = b.getFileName().toString(); return n.substring(0, n.length() - ".res.bin".length()); }

    static String resolveWasmMerge() {
        // In the official image, WASM_MERGE=/opt/emsdk/… (pinned emsdk 5.0.6) is set
        // by the Dockerfile and always wins. wasm-dis/wasm-as are its siblings.
        String env = System.getenv("WASM_MERGE");
        if (env != null && Files.isExecutable(Path.of(env))) return env;
        for (String p : System.getenv().getOrDefault("PATH", "").split(":")) {
            Path c = Path.of(p, "wasm-merge");
            if (Files.isExecutable(c)) return c.toString();
        }
        return null;
    }

    /** Resolves a Binaryen tool (wasm-dis/wasm-as/wasm-opt) next to wasm-merge, else PATH. */
    static String binaryen(String tool, String wasmMerge) {
        if (wasmMerge != null) {
            Path sib = Path.of(wasmMerge).toAbsolutePath().getParent().resolve(tool);
            if (Files.isExecutable(sib)) return sib.toString();
        }
        for (String p : System.getenv().getOrDefault("PATH", "").split(":")) {
            Path c = Path.of(p, tool);
            if (Files.isExecutable(c)) return c.toString();
        }
        System.err.println("error: Binaryen tool '" + tool + "' not found (emsdk required)"); System.exit(1); return null;
    }

    /** Checks in streaming (line by line) that no import outside typst_env remains. */
    static void sanityImports(String watFile) throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern imp = Pattern.compile("\\(import \"([^\"]+)\"");
        try (var br = Files.newBufferedReader(Path.of(watFile), java.nio.charset.StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                var m = imp.matcher(line);
                if (m.find() && !m.group(1).equals("typst_env")) bad.add(m.group(0));
            }
        }
        if (!bad.isEmpty()) { System.err.println("error: remaining non-typst_env imports: " + bad); System.exit(1); }
    }

    static void exec(List<String> cmd) throws IOException, InterruptedException {
        int rc = new ProcessBuilder(cmd).inheritIO().start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }

    /** exec with stdout redirected to a file (avoids capturing 400 MB in a String). */
    static void execToFile(List<String> cmd, String outFile) throws IOException, InterruptedException {
        int rc = new ProcessBuilder(cmd).redirectOutput(new java.io.File(outFile))
            .redirectError(ProcessBuilder.Redirect.INHERIT).start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }
}
