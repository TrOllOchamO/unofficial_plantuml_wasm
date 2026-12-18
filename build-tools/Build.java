// PROVENANCE: home-grown tool. Category: GLUE (build). Source-launch from the
// project root: `java build-tools/Build.java [--native] [--online] [--show]
// <config.properties> [mvn args…]`.
//
// SINGLE ENTRY POINT of the build. There is no default build: the argument is
// the path of a build configuration (configs/ holds ready-made ones). The
// file lists only what it turns on: a key it does not set is OFF (the pom
// values: false, fonts none); an unknown or duplicated key fails, with a
// suggestion for a likely typo; a build with no diagram family or no output
// format fails. Every resolved value is passed as -Dkey=value. Then: fetches
// the pristine PlantUML jar if absent (sha256 verified), bootstraps the
// patched jar, runs mvn, the postprocess (→ dist/<name>/plantuml.wasm, <name>
// = the file name without .properties) and the license report
// (→ dist/<name>/licenses/LICENSE.md, build-tools/LicenseReport.java).
//
//   java build-tools/Build.java                                     # usage + configs/
//   java build-tools/Build.java --show configs/gantt-only.properties   # resolved axes
//   java build-tools/Build.java --native --online configs/full.properties
//
// --native: first prepares the NATIVE dependencies:
// DejaVu fonts (pinned sha256) + recompilation of the C modules from the
// vendored source (third-party/*/build-emcc.sh, pinned emsdk; graphviz
// incremental via stamp). Parity defaults: TeaVM optimizationLevel = env OPT
// or FULL; name-section strip (RELEASE=1) at postprocess when RELEASE is
// unset. This is the Docker image's default CMD. Without --native
// (Java-only iteration): neither fonts nor C modules are (re)built, the
// existing ones are reused.
//
// The pom holds the axis LIST (its first <properties> block) and the OFF
// value of each axis. A -D passed here as an extra argument wins over the
// file (the last -D seen wins on the Maven side). TeaVM's optimization level
// is a build mode, not a feature: env OPT (default FULL).

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Build {

    static final Path PATCHED_JAR = Path.of(".cache/build/plantuml-patched.jar");
    static final String PLANTUML_VERSION = "1.2026.6";
    static final String PLANTUML_SHA256 = "e620ae095a2ba0134d3c33fd5ae34ff01e785f3df1796c0898802b8761a033a8";

    public static void main(String[] args) throws Exception {
        if (!Files.exists(Path.of("pom.xml"))) {
            System.err.println("error: run from the project root (pom.xml not found)");
            System.exit(2);
        }

        // REPRODUCIBILITY GUARD RAIL: build ONLY inside the official Docker image.
        // The Dockerfile pins the WHOLE toolchain (JDK 25, TeaVM 0.13.1+patch, emsdk
        // 5.0.6, typst 0.15.1, PlantUML jar sha256, DejaVu 2.37-8)
        // and sets the PLANTUML_WASM_CONTAINER=1 marker. Outside the container, the
        // host toolchain (emsdk/wasm-merge/wasm-dis/JDK) SILENTLY diverges from the
        // reference wasm, precisely the drift we refuse. A single build path = zero
        // possible divergence. See Dockerfile (pinned toolchain) + README.md.
        if (!"1".equals(System.getenv("PLANTUML_WASM_CONTAINER"))) {
            System.err.println(
                "error: building outside the container is FORBIDDEN (reproducibility).\n"
              + "  This project builds ONLY through the official Docker image, which\n"
              + "  pins the whole toolchain. From the repo root:\n"
              + "      make build CONFIG=<file>  # dist/<file name>/plantuml.wasm\n"
              + "  Why: outside the container, the host's emsdk/wasm-merge/wasm-dis/JDK\n"
              + "  diverge from the pinned versions → non-reproducible wasm. Pins:\n"
              + "  Dockerfile. (Expected marker: PLANTUML_WASM_CONTAINER=1.)");
            System.exit(3);
        }
        requireOriginJdk();

        // 1. Split our options (--native, --online, --show, <config>) from the mvn args.
        List<String> userArgs = new ArrayList<>(List.of(args));
        boolean online = userArgs.remove("--online");
        boolean nativePrep = userArgs.remove("--native");
        boolean show = userArgs.remove("--show");
        if (userArgs.remove("--list")) {
            userArgs.remove("");
            listChoices(userArgs.isEmpty() ? "all" : userArgs.get(0));
            return;
        }
        userArgs.remove("");                 // an unset CONFIG may arrive as an empty argument
        String configArg = null;
        for (String a : userArgs) if (!a.startsWith("-")) { configArg = a; break; }
        if (configArg == null) { usage(null); System.exit(2); }
        userArgs.remove(configArg);
        Path config = Path.of(configArg);
        if (!Files.isRegularFile(config)) { usage("no such build configuration: " + configArg); System.exit(2); }
        if (!config.getFileName().toString().endsWith(".properties")) {
            usage("a build configuration is a .properties file: " + configArg); System.exit(2);
        }
        String buildName = config.getFileName().toString().replaceFirst("\\.properties$", "");
        Path distDir = Path.of("dist", buildName);
        Path distWasm = distDir.resolve("plantuml.wasm");
        boolean hasGoal = userArgs.stream().anyMatch(a -> !a.startsWith("-"));
        boolean offline = userArgs.contains("-o") || userArgs.contains("--offline");

        // 2. Config file (+ OFF for the keys it does not set) → -D for every
        //    axis, before the user args (theirs win: the last -D seen wins).
        List<String> fileProps = readConfig(config);
        if (show) { showConfig(config, fileProps); return; }
        System.out.println("[build] " + config + " → " + distWasm);

        // Third-party records: every pin recorded and reviewed, notices up to
        // date (build-tools/ThirdParty.java). A drift refuses the build.
        int tp = new ProcessBuilder("java", "build-tools/ThirdParty.java", "--check").inheritIO().start().waitFor();
        if (tp != 0) {
            System.err.println("[build] REFUSED: the third-party records of THIRD-PARTY.md do not match the repository (above)");
            System.exit(tp);
        }

        // 2bis. NATIVE preparation (--native): fonts + C
        //       modules. Must happen BEFORE mvn: the fonts feed generate-sources,
        //       the C modules feed the postprocess (multi-memory merge).
        toolchainCheck();
        if (nativePrep) nativePrep();
        boolean hasOpt = false;
        for (String a : userArgs) if (a.startsWith("-Dteavm.optimizationLevel")) hasOpt = true;
        if (!hasOpt) userArgs.add("-Dteavm.optimizationLevel="
                + System.getenv().getOrDefault("OPT", "FULL"));

        // 3. Bootstrap: pristine jar (fetched if absent, sha256 verified) then
        //    patched jar (defaults; generate-sources regenerates it with the real flags).
        Path pristine = Path.of(System.getProperty("user.home"),
                ".m2/repository/net/sourceforge/plantuml/plantuml/" + PLANTUML_VERSION
                + "/plantuml-" + PLANTUML_VERSION + ".jar");
        fetchPristineJar(pristine);
        if (!Files.exists(PATCHED_JAR)) {
            System.out.println("[build] bootstrap patched jar (system dependency resolved before generate-sources)");
            exec(List.of("java", "build-tools/StripPlantumlDriver.java", pristine.toString(), PATCHED_JAR.toString()));
        }

        // 3bis. GLOBAL build stamp: the final wasm is a pure function of
        // (src/ sources, pom, patches/, build-tools/, C modules, mvn flags,
        // OPT/RELEASE). If nothing changed since the last SUCCESSFUL build,
        // mvn+TeaVM+postprocess (~2.5 min) would reproduce the same useful
        // bytes: skip everything. Signature = file contents; the generated
        // sources are stable thanks to the generators' stamps.
        String release = System.getenv("RELEASE") != null ? System.getenv("RELEASE")
                : nativePrep ? "1" : "";
        String buildSig = buildSignature(fileProps, userArgs, release);
        Path buildStamp = Path.of("target/.build-" + buildName + ".stamp");
        Path inventory = Path.of("target/inventory-" + buildName);
        if (Files.exists(distWasm) && Files.exists(inventory) && Files.exists(buildStamp)
                && buildSig.equals(Files.readString(buildStamp).trim())) {
            System.out.println("[build] up to date (stamp): no input changed since the"
                    + " last successful '" + buildName + "' build → " + distWasm + " kept");
            // The report also names the source commit, which a commit made
            // after the build changes: rewritten from this build's own inventory.
            licenseReport(buildName, config, distDir, inventory);
            return;
        }

        // 4. mvn: offline by default (first build on a machine: `--online`).
        List<String> mvn = new ArrayList<>();
        mvn.add("mvn");
        if (!offline && !online) mvn.add("-o");
        mvn.addAll(fileProps);
        mvn.addAll(userArgs);
        if (!hasGoal) mvn.add("package");
        System.out.println("[build] " + String.join(" ", mvn));
        exec(mvn);

        // 5. Postprocess (multi-memory merge + WAT strip → dist/<name>/plantuml.wasm)
        //    when the TeaVM wasm was (re)produced. RELEASE inherited from the environment.
        boolean producesWasm = !hasGoal
                || userArgs.stream().anyMatch(a -> a.equals("package") || a.equals("install") || a.equals("verify"));
        if (producesWasm && Files.exists(Path.of("target/webapp/plantuml"))) {
            Files.createDirectories(distDir);
            List<String> pp = List.of("java", "build-tools/PostprocessDriver.java", distWasm.toString());
            // On a full native build, strip the name-section by
            // default (RELEASE=1) unless the caller already set it.
            if (nativePrep && System.getenv("RELEASE") == null) execEnv(Map.of("RELEASE", "1"), pp);
            else exec(pp);
            // This build's inventory, kept apart: target/ is shared by every
            // named build, the next one overwrites the files it reads.
            Files.createDirectories(inventory);
            Files.copy(Path.of("target/linked-components.txt"), inventory.resolve("linked-components.txt"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(Path.of("target/linked-functions.txt"), inventory.resolve("linked-functions.txt"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(Path.of("target/generated-sources/wasm/org/plantumlwasm/embed/StdlibData.java"),
                    inventory.resolve("StdlibData.java"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(Path.of("target/generated-sources/wasm/org/plantumlwasm/embed/ThemeData.java"),
                    inventory.resolve("ThemeData.java"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            licenseReport(buildName, config, distDir, inventory);
            // Stamp written only AFTER a fully successful pipeline, with the
            // signature taken BEFORE it: an input edited while the build ran
            // must leave the stamp stale.
            Files.createDirectories(Path.of("target"));
            Files.writeString(buildStamp, buildSig);
        }
    }

    /** dist/<name>/licenses/ (its LICENSE.md and the texts) from the inventory of the build. */
    static void licenseReport(String buildName, Path config, Path distDir, Path inventory)
            throws IOException, InterruptedException {
        exec(List.of("java", "build-tools/LicenseReport.java", buildName, config.toString(),
                distDir.resolve("licenses/LICENSE.md").toString(), inventory.toString()));
    }

    /** Signature of the mvn+TeaVM+postprocess pipeline INPUTS. The EFFECTIVE
     *  RELEASE enters the key (name-section or not = different wasm): the env
     *  value alone would lie, --native implying RELEASE=1. Same for OPT. */
    static String buildSignature(List<String> fileProps, List<String> userArgs, String release) throws IOException {
        var md = sha256();
        md.update(String.join("\u0000", fileProps).getBytes());
        md.update(String.join("\u0000", userArgs).getBytes());
        // Font and theme FILES a configuration names: their content is an input.
        for (String p : fileProps)
            if (p.startsWith("-Dfeature.fonts.default=") || p.startsWith("-Dfeature.embed.themes="))
                for (String e : p.substring(p.indexOf('=') + 1).split(","))
                    if (UserFontDataGenerator.isPath(e) && Files.isRegularFile(Path.of(e.strip())))
                        md.update(Files.readAllBytes(Path.of(e.strip())));
        md.update(("OPT=" + System.getenv().getOrDefault("OPT", "FULL")
                + ";RELEASE=" + release).getBytes());
        for (String root : new String[]{"src", "patches", "build-tools", "pom.xml"}) {
            Path r = Path.of(root);
            if (!Files.exists(r)) continue;
            List<Path> files = new ArrayList<>();
            Files.walkFileTree(r, new java.nio.file.SimpleFileVisitor<>() {
                @Override public java.nio.file.FileVisitResult preVisitDirectory(Path d,
                        java.nio.file.attribute.BasicFileAttributes a) {
                    String n = d.getFileName().toString();
                    return (n.equals("cli-overlay") || n.equals("wrapper-classes") || n.equals("lib"))
                            ? java.nio.file.FileVisitResult.SKIP_SUBTREE
                            : java.nio.file.FileVisitResult.CONTINUE;
                }
                @Override public java.nio.file.FileVisitResult visitFile(Path f,
                        java.nio.file.attribute.BasicFileAttributes a) {
                    if (!f.getFileName().toString().endsWith(".class")) files.add(f);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
            files.sort(java.util.Comparator.comparing(Path::toString));
            // Contents, not dates: a touch or a checkout that restores the
            // same bytes must not rebuild.
            for (Path f : files) {
                try {
                    md.update((f + ":").getBytes());
                    md.update(Files.readAllBytes(f));
                } catch (IOException ignored) { }
            }
        }
        // The C modules are INPUTS of the downstream pipeline, built before
        // this signature. The patched jar is not: mvn rebuilds it during the
        // pipeline from inputs already signed above (pom, patches/,
        // build-tools/, the configuration); signing it made every source
        // change cost a second, useless build.
        for (Path f : new Path[]{Path.of("third-party/zlib/zlib-emcc.wasm"),
                Path.of("third-party/libjpeg/libjpeg-emcc.wasm"), Path.of("third-party/brotli/brotli-emcc.wasm"),
                Path.of("third-party/freetype/freetype-emcc.wasm"), Path.of("third-party/graphviz/graphviz-emcc.wasm"),
                Path.of("third-party/harfbuzz/harfbuzz-emcc.wasm"),
                // xetex enters the merge as the stage-2 bridge, not <lib>-emcc.wasm;
                // omitting it here let a rebuilt bridge slip past the postprocess skip.
                Path.of("third-party/xetex/xetex-bridge.wasm")}) {
            if (Files.exists(f)) {
                md.update((f + ":").getBytes());
                md.update(Files.readAllBytes(f));
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** Prepares the NATIVE dependencies: DejaVu fonts (pinned
     *  sha256) then C modules recompiled from the vendored source. The build-emcc.sh
     *  scripts remain the point of truth of the C compilation (not modified here);
     *  graphviz skips configure when its toolchain has not changed (.configured-with stamp). */
    static void nativePrep() throws IOException, InterruptedException {
        System.out.println("[build] == DejaVu fonts (pinned sha256) ==");
        exec(List.of("java", "build-tools/FetchFonts.java"));
        System.out.println("[build] == C modules from the vendored source (pinned emsdk) ==");
        for (String lib : new String[]{"zlib", "libjpeg", "brotli", "freetype", "graphviz", "harfbuzz", "xetex"}) {
            // Per-module skip stamp: the .wasm is a pure function of its
            // third-party/<lib> folder (scripts + shims + vendored source).
            // Signature = (size,mtime) of the whole folder EXCEPT the products
            // (obj/, .libs/, *.wasm…); any change reruns the script, which
            // keeps its own internal granularity (configure stamp).
            Path stamp = Path.of("third-party", lib, ".build-emcc.stamp");
            Path wasm = Path.of("third-party", lib, lib + "-emcc.wasm");
            String sig = dirSignature(Path.of("third-party", lib));
            // Products outside the folder that later steps read: a missing
            // one reruns the script even when the inputs did not change.
            boolean products = !lib.equals("xetex") || (Files.exists(Path.of(".cache/build/xetex-emcc/run/plantuml.fmt"))
                    && Files.exists(Path.of(".cache/build/xetex-emcc/run/xelatex.fmt"))
                    && Files.exists(Path.of("third-party/xetex/xetex-bridge.wasm")));
            if (products && Files.exists(wasm) && Files.exists(stamp)
                    && sig.equals(Files.readString(stamp).trim())) {
                System.out.println("[build] --- third-party/" + lib + ": up to date (stamp), skipped ---");
                continue;
            }
            System.out.println("[build] --- third-party/" + lib + " ---");
            execIn("third-party/" + lib, List.of("./build-emcc.sh"));
            Files.writeString(stamp, dirSignature(Path.of("third-party", lib)));
        }
        // Integrity of the materialized C trees (and all other provenance
        // rules) is enforced by ProvenanceGate, which mvn runs in
        // generate-sources on every build.
    }

    /** (size,mtime) signature of a C module's INPUTS: the whole folder except
     *  the build products (including them would invalidate the stamp on every
     *  run; same rule as the generators' stamps). */
    static String dirSignature(Path root) throws IOException {
        var md = sha256();
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(root, new java.nio.file.SimpleFileVisitor<>() {
            @Override public java.nio.file.FileVisitResult preVisitDirectory(Path d,
                    java.nio.file.attribute.BasicFileAttributes a) {
                String n = d.getFileName().toString();
                return (n.equals(".libs") || n.equals("obj") || n.equals(".deps")
                        || n.equals("native-install") || n.equals("native-bin")
                        || n.startsWith(".native-extract") || n.startsWith("native-"))
                        ? java.nio.file.FileVisitResult.SKIP_SUBTREE
                        : java.nio.file.FileVisitResult.CONTINUE;
            }
            @Override public java.nio.file.FileVisitResult visitFile(Path f,
                    java.nio.file.attribute.BasicFileAttributes a) {
                String n = f.getFileName().toString();
                if (!(n.endsWith(".wasm") || n.endsWith(".o") || n.endsWith(".a")
                        || n.endsWith(".lo") || n.endsWith(".la") || n.endsWith(".stamp")
                        || n.equals("config.h") || n.equals("config.status")
                        || n.equals("config.log") || n.equals("Makefile")))
                    files.add(f);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
        files.sort(java.util.Comparator.comparing(Path::toString));
        for (Path f : files) {
            try {
                md.update((f + ":" + Files.size(f) + ":"
                        + Files.getLastModifiedTime(f).toMillis()).getBytes());
            } catch (IOException ignored) { }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** The skip stamps (C modules, builds) only describe the sources: the
     *  toolchain that compiled the products is the image's. Its pins (base
     *  images, the TeaVM clone, emsdk, the Maven seed) are fingerprinted from
     *  the Dockerfile; a change drops every skip stamp so everything is
     *  rebuilt with the new toolchain. A missing fingerprint is only
     *  recorded: the products in place were made by the current image. */
    static void toolchainCheck() throws IOException {
        Path df = Path.of("Dockerfile");
        if (!Files.exists(df)) return;
        var md = sha256();
        for (String line : Files.readAllLines(df))
            if (line.matches("^FROM\\s.*") || line.matches(".*(git clone|emsdk (install|activate)|mvn -q).*"))
                md.update((line.strip() + "\n").getBytes());
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        Path pin = Path.of(".cache/build/toolchain.sig");
        Files.createDirectories(pin.getParent());
        if (Files.exists(pin) && !Files.readString(pin).trim().equals(hex.toString())) {
            System.out.println("[build] the toolchain image changed: every C module and build is redone");
            for (String lib : new String[]{"zlib", "libjpeg", "brotli", "freetype", "graphviz", "harfbuzz", "xetex"})
                Files.deleteIfExists(Path.of("third-party", lib, ".build-emcc.stamp"));
            try (var s = Files.newDirectoryStream(Path.of("target"), ".build-*.stamp")) {
                for (Path f : s) Files.delete(f);
            } catch (java.nio.file.NoSuchFileException ignored) { }
        }
        Files.writeString(pin, hex.toString());
    }

    static java.security.MessageDigest sha256() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** The axes of a build configuration (every feature.* key of the pom, plus
     *  with their OFF value. */
    static Map<String, String> axes() throws IOException {
        Map<String, String> r = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : pomDefaults().entrySet())
            if (e.getKey().startsWith("feature.")) r.put(e.getKey(), e.getValue());
        return r;
    }

    /** Config file → -Dkey=value for EVERY axis (unset key = its OFF value).
     *  Unknown or duplicated key, or nothing to render → loud failure. */
    static List<String> readConfig(Path config) throws IOException {
        Map<String, String> axes = axes();
        Map<String, String> values = new LinkedHashMap<>(axes);
        Map<String, Integer> seen = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        int n = 0;
        for (String line : Files.readAllLines(config)) {
            n++;
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (!t.contains("=")) { errors.add(config + ":" + n + ": expected key=value, got '" + t + "'"); continue; }
            int eq = t.indexOf('=');
            String key = t.substring(0, eq).trim(), val = t.substring(eq + 1).trim();
            if (!axes.containsKey(key)) {
                String hint = closest(key, axes.keySet());
                errors.add(config + ":" + n + ": unknown key '" + key + "'"
                        + (hint != null ? "\n    did you mean '" + hint + "'?" : ""));
                continue;
            }
            if (seen.containsKey(key)) { errors.add(config + ":" + n + ": '" + key + "' already set on line " + seen.get(key)); continue; }
            seen.put(key, n);
            if (axes.get(key).equals("false") && !val.equals("true") && !val.equals("false"))
                errors.add(config + ":" + n + ": '" + key + "' takes true or false, got '" + val + "'");
            if (key.equals("feature.embed.themes") && (val.equals("true") || val.equals("false")))
                errors.add(config + ":" + n + ": '" + key + "' lists theme names (e.g. minty,plain), or all, or none; got '" + val + "'");
            if (key.equals("feature.locales")) {
                if (val.equals("true") || val.equals("false"))
                    errors.add(config + ":" + n + ": '" + key + "' lists language codes (e.g. en,fr,de), or all, or none; got '" + val + "'");
                else if (!val.equals("all") && !val.equals("none"))
                    for (String code : val.split(",")) {
                        String c = code.strip();
                        if (!JDK_LANGUAGES.contains(c)) {
                            String hint = closest(c, JDK_LANGUAGES);
                            errors.add(config + ":" + n + ": '" + key + "': no JDK locale data for '" + c + "'"
                                    + (hint != null ? "\n    did you mean '" + hint + "'?" : "")
                                    + "\n    the codes: make list locales");
                        }
                    }
            }
            if (key.equals("feature.embed.stdlib") && (val.equals("true") || val.equals("false")))
                errors.add(config + ":" + n + ": '" + key + "' lists library names (e.g. c4,office), or all, or none; got '" + val + "'");
            values.put(key, val);
        }
        boolean family = false, format = false;
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (e.getKey().startsWith("feature.factory.") && e.getValue().equals("true")) family = true;
            if (e.getKey().startsWith("feature.format.") && e.getValue().equals("true")) format = true;
        }
        if (errors.isEmpty() && !family) errors.add(config + ": no diagram family turned on (e.g. feature.factory.sequence=true)");
        if (errors.isEmpty() && !format) errors.add(config + ": no output format turned on (e.g. feature.format.svg=true)");
        if (!errors.isEmpty()) {
            for (String e : errors) System.err.println("error: " + e);
            System.err.println("\nA build configuration lists the axes it turns on; the others are off."
                    + "\nAxes and values: docs/configurability.md; examples: configs/.");
            System.exit(2);
        }
        List<String> props = new ArrayList<>();
        for (Map.Entry<String, String> e : values.entrySet()) props.add("-D" + e.getKey() + "=" + e.getValue());
        return props;
    }

    /** The languages of the JDK of the build (the reference CLI's): what
     *  feature.locales can name; build-tools/JdkLocaleDataGenerator.java
     *  takes their locale data from the same JDK. */
    static final List<String> JDK_LANGUAGES = jdkLanguages();

    static List<String> jdkLanguages() {
        java.util.TreeSet<String> langs = new java.util.TreeSet<>();
        for (java.util.Locale l : java.util.Locale.getAvailableLocales())
            if (!l.getLanguage().isEmpty()) langs.add(l.getLanguage());
        return List.copyOf(langs);
    }

    /** The axis name closest to a misspelled key (edit distance), or null. */
    static String closest(String key, java.util.Collection<String> names) {
        String best = null;
        int bestD = Integer.MAX_VALUE;
        for (String c : names) {
            int[] prev = new int[c.length() + 1], cur = new int[c.length() + 1];
            for (int j = 0; j <= c.length(); j++) prev[j] = j;
            for (int i = 1; i <= key.length(); i++) {
                cur[0] = i;
                for (int j = 1; j <= c.length(); j++)
                    cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1,
                            prev[j - 1] + (key.charAt(i - 1) == c.charAt(j - 1) ? 0 : 1));
                int[] t = prev; prev = cur; cur = t;
            }
            if (prev[c.length()] < bestD) { bestD = prev[c.length()]; best = c; }
        }
        return bestD <= Math.max(2, key.length() / 4) ? best : null;
    }

    /** --show: the resolved axes of a configuration, the ones it turns on first. */
    static void showConfig(Path config, List<String> props) throws IOException {
        Map<String, String> off = axes();
        List<String> on = new ArrayList<>(), rest = new ArrayList<>();
        for (String p : props) {
            String kv = p.substring(2), k = kv.substring(0, kv.indexOf('='));
            (kv.substring(k.length() + 1).equals(off.get(k)) ? rest : on).add(kv);
        }
        System.out.println(config + " (" + on.size() + " axes set, " + rest.size() + " off):");
        for (String kv : on) System.out.println("  " + kv);
        System.out.println("off:");
        for (String kv : rest) System.out.println("  " + kv);
    }

    /** Usage, an optional error first, then the ready-made configurations. */
    /** The reference CLI runs on this JDK and the locale data, the case
     *  tables and the refs come from it, while the OpenJDK ports and the C
     *  modules are pinned to one release: a JDK update would compare the
     *  wasm against another release's outputs. */
    static void requireOriginJdk() throws IOException {
        Matcher m;
        try (var dirs = Files.list(Path.of("patches/upstream"))) {
            m = dirs.map(d -> Pattern.compile("openjdk-jdk25u-jdk-(\\d+\\.\\d+\\.\\d+)-ga")
                            .matcher(d.getFileName().toString()))
                    .filter(Matcher::matches).findFirst().orElseThrow();
        }
        Runtime.Version v = Runtime.version();
        String running = v.feature() + "." + v.interim() + "." + v.update();
        if (!running.equals(m.group(1))) {
            System.err.println("error: the JDK is " + v + ", the OpenJDK ports and the C modules are from "
                + m.group(1) + " (patches/upstream/" + m.group() + "): pin that release in the Dockerfile");
            System.exit(3);
        }
    }

    static void usage(String error) throws IOException {
        if (error != null) System.err.println("error: " + error + "\n");
        System.err.println("Usage: java build-tools/Build.java [--native] [--online] [--show] <config.properties> [mvn args]"
                + "\n       java build-tools/Build.java --list [themes|fonts|stdlib|locales]   (the names a configuration can use)"
                + "\n       (from the host: make build CONFIG=<config.properties>, make list [themes|fonts|stdlib|locales])"
                + "\n\nThere is no default build. Ready-made configurations (configs/):");
        List<Path> files = new ArrayList<>();
        try (var st = Files.newDirectoryStream(Path.of("configs"), "*.properties")) { st.forEach(files::add); }
        files.sort(java.util.Comparator.comparing(f -> f.getFileName().toString().replaceFirst("\\.properties$", "")));
        int w = files.stream().mapToInt(f -> ("configs/" + f.getFileName()).length()).max().orElse(0);
        for (Path f : files) {
            String name = f.getFileName().toString().replaceFirst("\\.properties$", "");
            String first = Files.readAllLines(f).stream().findFirst().orElse("");
            String desc = first.startsWith("# " + name + ":") ? first.substring(name.length() + 3).trim() : "";
            System.err.printf("  %-" + w + "s  %s%n", "configs/" + name + ".properties", desc);
        }
    }

    /** Pom defaults = first <properties> block (project level, before the
     *  profiles). Key → value, self-closing or empty tag → "". */
    static Map<String, String> pomDefaults() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        int start = pom.indexOf("<properties>");
        int end = pom.indexOf("</properties>", start);
        String block = pom.substring(start + "<properties>".length(), end);
        Map<String, String> map = new LinkedHashMap<>();
        Matcher m = Pattern.compile("<([a-zA-Z][\\w.]*+)(?:\\s*/>|>([^<]*)</\\1>)").matcher(block);
        while (m.find()) map.put(m.group(1), m.group(2) == null ? "" : m.group(2).trim());
        return map;
    }

    /** Fetches the pristine PlantUML jar into ~/.m2 (Maven Central, PINNED
     *  sha256) if absent. Verifies the sha256 in all cases (already-present jar included). */
    /** `--list [themes|fonts|stdlib|locales]`: the names the list-valued keys
     *  accept, each with its license (THIRD-PARTY.md, the registry the license
     *  report uses) and its authors. Themes and libraries are read from the
     *  pinned PlantUML jar; a theme's author comes from its own header. */
    static void listChoices(String what) throws Exception {
        if (!List.of("all", "themes", "fonts", "stdlib", "locales").contains(what)) {
            System.err.println("usage: make list [themes|fonts|stdlib|locales]");
            System.exit(2);
        }
        Map<String, LicenseReport.License> lic = new LinkedHashMap<>();
        List<LicenseReport.Component> comps = new ArrayList<>();
        LicenseReport.parseRegistry(lic, comps);
        Path jar = Path.of(System.getProperty("user.home"), ".m2/repository/net/sourceforge/plantuml/plantuml/"
                + PLANTUML_VERSION + "/plantuml-" + PLANTUML_VERSION + ".jar");
        fetchPristineJar(jar);
        java.util.TreeMap<String, String> themeAuthors = new java.util.TreeMap<>();
        java.util.TreeSet<String> libs = new java.util.TreeSet<>();
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(jar.toFile())) {
            var e = zf.entries();
            while (e.hasMoreElements()) {
                String n = e.nextElement().getName();
                if (n.startsWith("themes/puml-theme-") && n.endsWith(".puml")) {
                    String head = new String(zf.getInputStream(zf.getEntry(n)).readNBytes(2048),
                            java.nio.charset.StandardCharsets.UTF_8);
                    themeAuthors.put(n.substring("themes/puml-theme-".length(), n.length() - ".puml".length()),
                            headerField(head, "author").replaceAll("\\[([^]]+)]\\([^)]*\\)", "$1"));
                }
                int slash = n.indexOf('/', "stdlib/".length());
                if (n.startsWith("stdlib/") && slash > 0) libs.add(n.substring("stdlib/".length(), slash));
            }
        }
        boolean first = true;
        if (what.equals("all") || what.equals("fonts")) {
            List<List<String>> rows = new ArrayList<>();
            for (String[] f : new String[][]{{"dejavu-sans", "dejavu"}, {"dejavu-sans-mono", "dejavu"},
                    {"dejavu-serif", "dejavu"}, {"noto-emoji", "noto-emoji"}}) {
                LicenseReport.Component c = byId(comps, f[1]);
                rows.add(List.of(f[0], licenses(c), c == null ? "" : c.f.getOrDefault("copyright", "")));
            }
            first = section(first, "feature.fonts.default: these families and/or your .ttf/.otf files, comma-separated, or none",
                    rows);
        }
        if (what.equals("all") || what.equals("themes")) {
            List<List<String>> rows = new ArrayList<>();
            for (var t : themeAuthors.entrySet())
                rows.add(List.of(t.getKey(), licenses(byAtom(comps, "theme " + t.getKey())), t.getValue()));
            first = section(first, "feature.embed.themes: these themes and/or your theme files, comma-separated, or all, or none",
                    rows);
        }
        if (what.equals("all") || what.equals("stdlib")) {
            List<List<String>> rows = new ArrayList<>();
            for (String l : libs) {
                LicenseReport.Component c = byAtom(comps, "stdlib " + l);
                rows.add(List.of(l, licenses(c), c == null ? "" : c.f.getOrDefault("copyright", "")));
            }
            first = section(first, "feature.embed.stdlib: these libraries, comma-separated, or all, or none",
                    rows);
        }
        if (what.equals("all") || what.equals("locales")) {
            List<List<String>> rows = new ArrayList<>();
            LicenseReport.Component cldr = byId(comps, "jdk-locale-data");
            for (String c : JDK_LANGUAGES)
                rows.add(List.of(c, licenses(cldr), java.util.Locale.forLanguageTag(c).getDisplayLanguage(java.util.Locale.ENGLISH)));
            section(first, "feature.locales: these language codes, comma-separated, or all, or none",
                    rows);
        }
        System.out.println();
        System.out.println("A path (it contains a '/' or ends with .ttf, .otf or .puml) names a file of the project.");
        System.out.println("NONE: no license stated upstream. After a build, dist/<name>/licenses/LICENSE.md sums it up.");
    }

    static boolean section(boolean first, String title, List<List<String>> rows) {
        if (!first) System.out.println();
        System.out.println(title);
        int w0 = 4, w1 = 7;
        for (List<String> r : rows) { w0 = Math.max(w0, r.get(0).length()); w1 = Math.max(w1, r.get(1).length()); }
        System.out.printf("  %-" + w0 + "s  %-" + w1 + "s  %s%n", "name", "license", "authors");
        for (List<String> r : rows) System.out.printf("  %-" + w0 + "s  %-" + w1 + "s  %s%n", r.get(0), r.get(1), r.get(2));
        return false;
    }

    static String licenses(LicenseReport.Component c) {
        return c == null ? "(not in THIRD-PARTY.md)" : String.join(", ", c.licenses());
    }

    static LicenseReport.Component byId(List<LicenseReport.Component> comps, String id) {
        for (LicenseReport.Component c : comps) if (c.id.equals(id)) return c;
        return null;
    }

    /** The registry component whose `present` condition names ATOM. */
    static LicenseReport.Component byAtom(List<LicenseReport.Component> comps, String atom) {
        for (LicenseReport.Component c : comps)
            for (String alt : c.f.getOrDefault("present", "").split("\\|"))
                for (String part : alt.split("&"))
                    if (part.trim().equals(atom)) return c;
        return null;
    }

    /** `key: value` of a theme's front-matter header, or "". */
    static String headerField(String head, String key) {
        var m = java.util.regex.Pattern.compile("(?m)^" + key + ":[ \\t]*(.*)$").matcher(head);
        return m.find() ? m.group(1).trim() : "";
    }

    static void fetchPristineJar(Path jar) throws Exception {
        if (!Files.exists(jar)) {
            String url = "https://repo1.maven.org/maven2/net/sourceforge/plantuml/plantuml/"
                    + PLANTUML_VERSION + "/plantuml-" + PLANTUML_VERSION + ".jar";
            System.out.println("[build] pristine PlantUML jar absent → " + url);
            Files.createDirectories(jar.getParent());
            try (InputStream in = java.net.URI.create(url).toURL().openStream()) {
                Files.copy(in, jar);
            }
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(Files.readAllBytes(jar));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        if (!PLANTUML_SHA256.equals(hex.toString())) {
            System.err.println("[build] pristine jar sha256 ERROR: expected " + PLANTUML_SHA256
                    + ", got " + hex);
            System.exit(1);
        }
    }

    static void exec(List<String> cmd) throws IOException, InterruptedException {
        int rc = new ProcessBuilder(cmd).inheritIO().start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }

    /** exec in a working directory (for the third-party/ build-emcc.sh scripts). */
    static void execIn(String dir, List<String> cmd) throws IOException, InterruptedException {
        int rc = new ProcessBuilder(cmd).directory(new java.io.File(dir)).inheritIO().start().waitFor();
        if (rc != 0) { System.err.println("failed: (" + dir + ") " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }

    /** exec with overridden environment variables (inherited + env). */
    static void execEnv(Map<String, String> env, List<String> cmd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
        pb.environment().putAll(env);
        int rc = pb.start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }
}
