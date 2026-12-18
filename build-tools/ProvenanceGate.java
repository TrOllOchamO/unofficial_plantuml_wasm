// PROVENANCE: our own build tool. Category: GLUE (build).
//
// THE single provenance mechanism, run on EVERY build (generate-sources,
// before anything is compiled). It merges the former MaterializeDriver,
// VendorCheck, ManifestCheck and PortDiff into one gate that either produces
// a fully-traced source set or REFUSES the build. No separate audit command:
// if it builds, provenance holds.
//
//  1. MATERIALIZE derived Java sources. The repository does not commit them;
//     per origin, patches/upstream/<origin>/ carries:
//       origin.properties  pinned upstream (repo, ref, raw download base URL)
//       files.list         <sha256:16 pristine> <sha256:16 final> <path> -> <dest>
//       <origin>.patch     ONE unified diff = the whole local delta, reviewable
//     Pristines are cached under .cache/build/upstream (fetched on first build,
//     sha-verified on fetch AND on use), copied to
//     target/generated-sources/upstream, patched, then every output is
//     sha-verified. A stamp skips the work when inputs and outputs are intact.
//
//  2. REFUSE undeclared code. Every committed code file (.java of the source
//     roots, and committed .c/.h/.sh/.typ via git ls-files) must start with a
//     PROVENANCE/UPSTREAM declaration (or carry an upstream Copyright/SPDX
//     header). A file whose body claims third-party origin (upstream license
//     header or PORT category) must also carry an UPSTREAM pin. Copying a
//     file into the build without declaring where it comes from is a build
//     failure, not a review hazard.
//     OpenJDK code is GPLv2 with the Classpath Exception, which allows
//     linking it with code under other licenses, not mixing both in one
//     file: a file pinned on OpenJDK must carry that license header, and
//     the TeaVM and PlantUML patches must not add Oracle code to a file of
//     theirs (Apache-2.0), only new files with that header.
//
//  3. REFUSE a stale or incomplete MANIFEST. Every artifact path cited by
//     patches/MANIFEST.md must exist; every deviation artifact (materialized
//     overlay, ASM surgeon, TeaVM patch) must be cited by an entry.
//
//  4. REFUSE drifted C trees. The vendored trees are materialized by the
//     sha-pinned fetch-*.sh scripts and are invisible to git: each tree
//     present on disk is compared to its committed PROVENANCE.sha256
//     manifest (build products excluded). `--pin-vendors` regenerates the
//     manifests against the pinned tarballs (explicit, shows up in review).
//
// Manual runs: `java build-tools/ProvenanceGate.java` (same gate, standalone).

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ProvenanceGate {

    static final Path ORIGINS = Path.of("patches/upstream");
    static final Path OUT = Path.of("target/generated-sources/upstream");
    static final Path CACHE = Path.of(".cache/build/upstream");
    static final Path STAMPS = Path.of("target/upstream-stamps");
    static final Path MANIFEST = Path.of("patches/MANIFEST.md");

    static final List<String> errors = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        boolean pinVendors = args.length > 0 && args[0].equals("--pin-vendors");
        if (pinVendors) {
            for (Vendor v : VENDORS) pinVendor(v);
            return;
        }
        // The files of a tree that the vendor check compares with its
        // manifest (tests/LicenseCases.java).
        if (args.length == 2 && args[0].equals("--tree")) {
            for (String f : treeFiles(new Vendor("tree", args[1], null, null, null))) System.out.println(f);
            return;
        }
        // The OpenJDK license rules on given files and patches (tests/LicenseCases.java).
        if (args.length > 1 && args[0].equals("--check")) {
            for (int i = 1; i < args.length; i++) {
                Path p = Path.of(args[i]);
                if (args[i].endsWith(".patch")) checkPatchSections(p);
                else checkJdkHeader(args[i], Files.readString(p));
            }
            for (String e : errors) System.out.println("[provenance] " + e);
            System.exit(errors.isEmpty() ? 0 : 1);
        }
        materializeAll();
        checkDeclarations();
        checkManifest();
        for (Vendor v : VENDORS) checkVendor(v);
        if (errors.isEmpty()) {
            System.out.println("[provenance] OK: origins materialized and verified, declarations"
                    + " complete, manifest alive, vendored trees conform");
            return;
        }
        for (String e : errors) System.err.println("[provenance] " + e);
        System.err.println("[provenance] BUILD REFUSED: " + errors.size() + " provenance error(s)."
                + " Every source must have a declared, verifiable origin.");
        System.exit(1);
    }

    // ------------------------------------------------------------------
    // 1. Materialization of derived Java sources
    // ------------------------------------------------------------------

    record Entry(String shaPristine, String shaFinal, String upath, String dest) {}

    static void materializeAll() throws Exception {
        if (!Files.isDirectory(ORIGINS)) return;
        Files.createDirectories(STAMPS);
        java.util.Set<Path> declared = new java.util.HashSet<>();
        try (var s = Files.list(ORIGINS)) {
            for (Path odir : s.filter(Files::isDirectory).sorted().toList())
                for (Entry e : materialize(odir)) declared.add(OUT.resolve(e.dest).normalize());
        }
        pruneUndeclared(declared);
    }

    /** OUT holds only what the origins declare now: a file dropped from a
     *  files.list (or a whole origin, e.g. after a PlantUML version change)
     *  would otherwise stay on disk and still be compiled. */
    static void pruneUndeclared(java.util.Set<Path> declared) throws IOException {
        if (!Files.isDirectory(OUT)) return;
        List<Path> stale;
        try (var w = Files.walk(OUT)) {
            stale = w.filter(Files::isRegularFile).filter(f -> !declared.contains(f.normalize())).toList();
        }
        for (Path f : stale) Files.delete(f);
        if (!stale.isEmpty())
            System.out.println("[provenance] removed " + stale.size() + " undeclared file(s) from " + OUT);
    }

    static List<Entry> materialize(Path odir) throws Exception {
        String oname = odir.getFileName().toString();
        Properties props = new Properties();
        try (var in = Files.newInputStream(odir.resolve("origin.properties"))) { props.load(in); }
        String repo = props.getProperty("repo").trim(), ref = props.getProperty("ref").trim();
        String raw = props.getProperty("raw").trim();
        Path patch = odir.resolve(oname + ".patch");
        List<Entry> entries = new ArrayList<>();
        for (String line : Files.readAllLines(odir.resolve("files.list"))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            int arrow = line.lastIndexOf(" -> ");
            String[] left = line.substring(0, arrow).split(" ", 3);
            entries.add(new Entry(left[0], left[1], left[2], line.substring(arrow + 4).trim()));
        }

        String stamp = sha(Files.readAllBytes(odir.resolve("origin.properties")))
                + sha(Files.readAllBytes(odir.resolve("files.list")))
                + sha(Files.readAllBytes(patch));
        Path stampFile = STAMPS.resolve(oname + ".stamp");
        if (Files.exists(stampFile) && stamp.equals(Files.readString(stampFile).trim())
                && outputsIntact(entries)) {
            System.out.println("[provenance] " + oname + ": up to date (stamp), skipped");
            return entries;
        }

        Path cache = CACHE.resolve(repo.replace('/', '_') + "@" + ref);
        for (Entry e : entries) {
            Path c = cache.resolve(e.upath);
            if (!Files.exists(c) || !sha(Files.readAllBytes(c)).equals(e.shaPristine)) {
                String url = raw + e.upath;
                System.out.println("[provenance] fetch " + url);
                Files.createDirectories(c.getParent());
                try {
                    // EXPLICIT timeouts: openStream() without a timeout once
                    // blocked a build for 18 h in a container with no network
                    // route (silent SYN drop). 30 s covers any legitimate
                    // raw.githubusercontent fetch; beyond that we want the
                    // LOUD failure below.
                    java.net.URLConnection conn = java.net.URI.create(url).toURL().openConnection();
                    conn.setConnectTimeout(30_000);
                    conn.setReadTimeout(30_000);
                    try (InputStream in = conn.getInputStream()) {
                        Files.copy(in, c, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException ex) {
                    throw new IOException("cannot fetch pinned upstream " + url
                            + " (first build needs network for origins; later builds use "
                            + CACHE + "): " + ex.getMessage());
                }
                String got = sha(Files.readAllBytes(c));
                if (!got.equals(e.shaPristine))
                    throw new IOException(url + ": sha256 " + got + " != pinned " + e.shaPristine
                            + " (upstream ref moved?)");
            }
        }
        for (Entry e : entries) {
            Path dst = OUT.resolve(e.dest);
            Files.createDirectories(dst.getParent());
            Files.copy(cache.resolve(e.upath), dst, StandardCopyOption.REPLACE_EXISTING);
        }
        // Run from OUT with the search for a repository stopped above it:
        // git applies the patch as outside any repository, whatever the
        // .git of the tree is (a submodule's .git file points outside the
        // container's mount, and git refuses to work in it).
        Path out = OUT.toAbsolutePath();
        ProcessBuilder apply = new ProcessBuilder("git", "apply", "--unsafe-paths",
                patch.toAbsolutePath().toString()).directory(out.toFile()).inheritIO();
        apply.environment().put("GIT_CEILING_DIRECTORIES", out.getParent().toString());
        if (apply.start().waitFor() != 0)
            throw new IOException("failed: git apply " + patch + " in " + OUT);
        for (Entry e : entries) {
            String got = sha(Files.readAllBytes(OUT.resolve(e.dest)));
            if (!got.equals(e.shaFinal))
                throw new IOException(e.dest + ": sha256 after patch " + got + " != expected "
                        + e.shaFinal + " (files.list and " + patch.getFileName() + " out of sync?)");
        }
        Files.writeString(stampFile, stamp);
        System.out.println("[provenance] " + oname + ": " + entries.size()
                + " files materialized and verified (" + repo + "@" + ref + ")");
        return entries;
    }

    static boolean outputsIntact(List<Entry> entries) throws Exception {
        for (Entry e : entries) {
            Path p = OUT.resolve(e.dest);
            if (!Files.exists(p) || !sha(Files.readAllBytes(p)).equals(e.shaFinal)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 2. Declarations on committed code
    // ------------------------------------------------------------------

    static void checkDeclarations() throws Exception {
        // Markers are concatenated at runtime so this tool does not flag itself.
        String gpl = "GNU General" + " Public License";
        String w3c = "World Wide Web" + " Consortium";
        String portCat = "Category: " + "PORT";
        for (String root : List.of("src/main/java", "build-tools", "patches/plantuml", "tests")) {
            if (!Files.isDirectory(Path.of(root))) continue;
            try (var s = Files.walk(Path.of(root))) {
                for (Path p : s.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                    String body = Files.readString(p);
                    if (!declared(body))
                        errors.add("UNDECLARED: " + p + " (add a leading // PROVENANCE: line:"
                                + " our own, shim, port...)");
                    boolean derived = body.contains(gpl) || body.contains(w3c)
                            || headHas(body, portCat);
                    if (derived && !body.lines().limit(40).anyMatch(l -> l.startsWith("// UPSTREAM:")))
                        errors.add("UNPINNED: " + p + " claims third-party origin but has no"
                                + " // UPSTREAM: pin");
                    checkJdkHeader(p.toString(), body);
                }
            }
        }
        Process ls = new ProcessBuilder("git", "ls-files", "*.c", "*.h", "*.sh", "*.typ").start();
        try (var br = new java.io.BufferedReader(new java.io.InputStreamReader(ls.getInputStream()))) {
            String f;
            while ((f = br.readLine()) != null) {
                if (f.isBlank() || !Files.exists(Path.of(f))) continue;
                boolean marked = false;
                int k = 0;
                for (String l : Files.readString(Path.of(f)).split("\n", 8)) {
                    if (k++ >= 6) break;
                    if (l.contains("PROVENANCE") || l.contains("UPSTREAM")
                            || l.contains("Copyright") || l.contains("SPDX")) { marked = true; break; }
                }
                if (!marked) errors.add("UNDECLARED: " + f + " (committed non-Java code)");
                checkJdkHeader(f, Files.readString(Path.of(f)));
            }
        }
        ls.waitFor();
        try (var s = Files.list(Path.of("patches/teavm"))) {
            for (Path p : s.filter(f -> f.toString().endsWith(".patch")).sorted().toList())
                checkPatchSections(p);
        }
        if (Files.isDirectory(ORIGINS))
            try (var s = Files.walk(ORIGINS)) {
                for (Path p : s.filter(f -> f.toString().endsWith(".patch")).sorted().toList())
                    if (!p.getFileName().toString().startsWith("openjdk-")) checkPatchSections(p);
            }
    }

    static final String CLASSPATH_EXCEPTION = "\"Classpath\" " + "exception";
    static final String ORACLE = "Oracle and/or its" + " affiliates";
    static final String JDK_PIN = "UPSTREAM: " + "openjdk/";

    static void checkJdkHeader(String file, String body) {
        boolean pinned = body.lines().anyMatch(l -> l.startsWith("// " + JDK_PIN) || l.startsWith(" * " + JDK_PIN));
        if (pinned && !body.contains(CLASSPATH_EXCEPTION))
            errors.add("UNLICENSED: " + file + " holds OpenJDK code (" + JDK_PIN + "...) without"
                    + " OpenJDK's GPLv2 + Classpath Exception header");
    }

    /** A section of a TeaVM or PlantUML patch adds lines to an existing
     *  file of theirs (Apache-2.0), or creates or wholly rewrites one (`git
     *  diff -B`): Oracle code may only come in the latter, with OpenJDK's
     *  license header. */
    static void checkPatchSections(Path patch) throws IOException {
        String file = null;
        boolean created = false;
        StringBuilder added = new StringBuilder();
        List<String> lines = new ArrayList<>(Files.readAllLines(patch));
        lines.add("diff --git end");
        for (String l : lines) {
            boolean head = l.startsWith("diff --git ") || (l.startsWith("--- a/") && file != null);
            if (head) {
                if (file != null) {
                    String a = added.toString();
                    if (created && a.contains(ORACLE) && !a.contains(CLASSPATH_EXCEPTION))
                        errors.add("UNLICENSED: " + patch + " creates " + file
                                + " with Oracle code but without OpenJDK's GPLv2 + Classpath Exception header");
                    if (!created && (a.contains(ORACLE) || a.contains(JDK_PIN)))
                        errors.add("MIXED: " + patch + " adds Oracle code to " + file
                                + ", a file under the upstream's license: put it in a file of its own");
                }
                file = null;
                created = false;
                added.setLength(0);
            }
            if (l.startsWith("+++ b/")) file = l.substring(6);
            else if (l.startsWith("new file mode") || l.equals("--- /dev/null")
                    || l.startsWith("dissimilarity index ")) created = true;
            else if (l.startsWith("+") && !l.startsWith("+++ ")) added.append(l, 1, l.length()).append('\n');
        }
    }

    static boolean declared(String body) {
        int n = 0;
        for (String l : body.split("\n", 46)) {
            if (n++ >= 45) break;
            if (l.startsWith("// PROVENANCE") || l.startsWith("// UPSTREAM:")
                    || l.trim().startsWith("* PROVENANCE")) return true;
        }
        return false;
    }

    static boolean headHas(String body, String needle) {
        int n = 0;
        for (String l : body.split("\n", 8)) {
            if (n++ >= 6) break;
            if (l.contains(needle)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 3. MANIFEST: cited artifacts alive, deviations covered
    // ------------------------------------------------------------------

    static final Pattern TICK = Pattern.compile("`([^`]+)`");
    static final List<String> ROOTS = List.of("src/", "patches/", "build-tools/", "examples/", "tests/");

    static void checkManifest() throws Exception {
        String body = Files.readString(MANIFEST);
        Set<String> citedFqns = new HashSet<>();
        StringBuilder allRows = new StringBuilder();
        for (String line : body.split("\n")) {
            if (!line.startsWith("| ") && !line.startsWith("> ")) continue;
            allRows.append(line).append('\n');
            Matcher m = TICK.matcher(line);
            while (m.find()) {
                for (String ref : expandBraces(m.group(1))) {
                    if (ref.matches("[a-z][\\w.]*\\.[A-Z]\\w*")) citedFqns.add(ref);
                    String p = resolvable(ref);
                    if (p != null && !Files.exists(Path.of(p)))
                        errors.add("STALE MANIFEST: cites `" + ref + "` which no longer exists"
                                + " (row: " + line.substring(0, Math.min(70, line.length())) + "…)");
                }
            }
        }
        if (Files.isDirectory(ORIGINS)) {
            try (var s = Files.list(ORIGINS)) {
                for (Path odir : s.filter(Files::isDirectory).sorted().toList()) {
                    for (String line : Files.readAllLines(odir.resolve("files.list"))) {
                        if (line.isBlank() || line.startsWith("#")) continue;
                        String dest = line.substring(line.lastIndexOf(" -> ") + 4).trim();
                        if (!dest.startsWith("net/")) continue;
                        String fqn = dest.replace(".java", "").replace('/', '.');
                        if (!citedFqns.contains(fqn))
                            errors.add("UNCOVERED: materialized overlay " + fqn + " has no manifest entry");
                    }
                }
            }
        }
        try (var s = Files.list(Path.of("patches/plantuml"))) {
            for (Path p : s.filter(f -> f.getFileName().toString().matches("Patch\\w+\\.java")).sorted().toList()) {
                String name = p.getFileName().toString().replace(".java", "");
                if (!allRows.toString().contains(name))
                    errors.add("UNCOVERED: surgeon " + name + " has no manifest entry");
            }
        }
        try (var s = Files.list(Path.of("patches/teavm"))) {
            for (Path p : s.filter(f -> f.toString().endsWith(".patch")).sorted().toList())
                if (!allRows.toString().contains(p.getFileName().toString()))
                    errors.add("UNCOVERED: patch " + p + " has no manifest entry");
        }
    }

    static String resolvable(String ref) {
        if (ref.contains("*") || ref.contains("<") || ref.contains(" ") || ref.contains("(")) return null;
        if (ref.startsWith("teavm/") && Files.exists(Path.of("patches").resolve(ref)))
            return "patches/" + ref;
        for (String r : ROOTS) if (ref.startsWith(r)) return ref;
        return null;
    }

    static List<String> expandBraces(String s) {
        int o = s.indexOf('{'), c = s.indexOf('}', o);
        if (o < 0 || c < 0) return List.of(s);
        List<String> out = new ArrayList<>();
        for (String mid : s.substring(o + 1, c).split(","))
            out.addAll(expandBraces(s.substring(0, o) + mid.trim() + s.substring(c + 1)));
        return out;
    }

    // ------------------------------------------------------------------
    // 4. Vendored C trees vs their committed sha manifests
    // ------------------------------------------------------------------

    record Vendor(String name, String root, String tarball, String fetch, String strip) {}

    static final List<Vendor> VENDORS = List.of(
        new Vendor("zlib",     "third-party/zlib/src",           null, null, null),
        new Vendor("libjpeg",  "third-party/libjpeg/src",        null, null, null),
        new Vendor("jdk-charsets", "third-party/jdk-charsets/src", null, null, null),
        new Vendor("harfbuzz", "third-party/harfbuzz/src", null, null, null),
        new Vendor("brotli",   "third-party/brotli/src",
                "third-party/brotli/dl/brotli-1.1.0.tar.gz",
                "third-party/brotli/fetch-brotli.sh",  "brotli-1.1.0/c"),
        new Vendor("freetype", "third-party/freetype/src",
                "third-party/freetype/dl/freetype-2.14.3.tar.xz",
                "third-party/freetype/fetch-freetype.sh", "freetype-2.14.3"),
        new Vendor("graphviz", "third-party/graphviz/src",
                "third-party/graphviz/dl/graphviz-14.1.5.tar.xz",
                "third-party/graphviz/fetch-graphviz.sh", "graphviz-14.1.5"),
        new Vendor("expat",    "third-party/graphviz/expat/src",
                "third-party/graphviz/expat/dl/expat-2.6.4.tar.xz",
                "third-party/graphviz/fetch-expat.sh", "expat-2.6.4"));

    /** Source files of the materialized tree on disk; in-tree autotools build
     *  products are excluded. Empty when the tree is not materialized yet
     *  (nothing from it can then be part of this build's compilation). */
    static List<String> treeFiles(Vendor v) throws Exception {
        Path r = Path.of(v.root);
        if (!Files.isDirectory(r)) return List.of();
        List<String> out = new ArrayList<>();
        try (var s = Files.walk(r)) {
            for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                if (Files.isSymbolicLink(p)) continue;
                String f = p.toString(), n = p.getFileName().toString();
                // Python writes __pycache__/ wherever a tool imports a .py of
                // the tree (pytest, an editor). The .py itself is checked.
                if (f.contains("/.libs/") || f.contains("/.deps/") || f.contains("/autom4te.cache/")
                        || f.contains("/obj/") || f.contains("/__pycache__/")) continue;
                if (n.endsWith(".o") || n.endsWith(".a") || n.endsWith(".lo") || n.endsWith(".la")
                        || n.endsWith(".Plo") || n.endsWith(".Po") || n.endsWith(".log")
                        || n.endsWith(".status") || n.endsWith(".pc") || n.endsWith(".dirstamp")) continue;
                if (n.equals("config.h") || n.equals("expat_config.h") || n.equals("graphviz_version.h")
                        || n.equals("libtool") || n.equals("stamp-h1") || n.equals(".configured-with")
                        || n.startsWith("a.out") || n.equals("a.wasm") || n.equals("Makefile")
                        || n.equals("gvedit.pro") || n.equals("run.sh") || n.equals("expat-config.cmake")
                        || n.equals("expat-config-version.cmake") || n.equals("expat-noconfig.cmake")
                        || n.endsWith(".install")) continue;
                out.add(f);
            }
        }
        return out;
    }

    static Path vendorManifest(Vendor v) {
        return Path.of(v.root).getParent().resolve("PROVENANCE.sha256");
    }

    static void checkVendor(Vendor v) throws Exception {
        List<String> files = treeFiles(v);
        if (files.isEmpty()) return;
        Path mf = vendorManifest(v);
        if (!Files.exists(mf)) {
            errors.add("VENDOR " + v.name + ": manifest missing (" + mf + ") - run --pin-vendors");
            return;
        }
        Map<String, String> want = new LinkedHashMap<>();
        for (String line : Files.readAllLines(mf)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String t = line.startsWith("!") ? line.substring(line.indexOf(' ') + 1) : line;
            want.put(t.substring(17), t.substring(0, 16));
        }
        for (String f : files) {
            String w = want.remove(f);
            if (w == null) errors.add("VENDOR " + v.name + ": " + f + " not in manifest (unpinned addition)");
            else if (!w.equals(sha(Files.readAllBytes(Path.of(f)))))
                errors.add("VENDOR " + v.name + ": " + f + " MODIFIED since pin. Restore it"
                        + " (rm the tree, the fetch script re-materializes it). If the change is"
                        + " really needed, do NOT edit the tree: carry it as a committed patch"
                        + " applied after extraction (same model as patches/upstream), so a fresh"
                        + " clone can reproduce it.");
        }
        for (String orphan : want.keySet())
            errors.add("VENDOR " + v.name + ": " + orphan + " in manifest but gone (unpinned removal)");
    }

    static void pinVendor(Vendor v) throws Exception {
        Map<String, Path> upstream = new LinkedHashMap<>();
        Path tmp = null;
        if (v.tarball != null) {
            if (!Files.exists(Path.of(v.tarball))) exec(List.of("sh", v.fetch));
            tmp = Files.createTempDirectory("vendor-" + v.name);
            String flag = v.tarball.endsWith(".xz") ? "-xJf" : "-xzf";
            exec(List.of("tar", flag, v.tarball, "-C", tmp.toString()));
            Path base = tmp.resolve(v.strip);
            try (var s = Files.walk(base)) {
                for (Path f : s.filter(Files::isRegularFile).toList())
                    upstream.put(base.relativize(f).toString(), f);
            }
        }
        TreeMap<String, String> lines = new TreeMap<>();
        int modified = 0, local = 0;
        for (String f : treeFiles(v)) {
            String sha = sha(Files.readAllBytes(Path.of(f)));
            String status = "";
            if (v.tarball != null) {
                String rest = f.substring(v.root.length() + 1);
                int slash = rest.indexOf('/');
                Path up = slash < 0 ? null : upstream.get(rest.substring(slash + 1));
                if (up == null) { status = "!local "; local++; }
                else if (!sha.equals(sha(Files.readAllBytes(up)))) { status = "!modified "; modified++; }
            }
            lines.put(f, status + sha + " " + f);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# Upstream-correspondence manifest - GENERATED by ProvenanceGate --pin-vendors,\n");
        sb.append("# verified on every build. !modified/!local statuses: justify in PROVENANCE.md.\n");
        for (String l : lines.values()) sb.append(l).append('\n');
        Files.writeString(vendorManifest(v), sb.toString());
        System.out.println("[provenance] " + v.name + ": " + lines.size() + " files pinned ("
                + modified + " !modified, " + local + " !local) -> " + vendorManifest(v));
        if (tmp != null) exec(List.of("rm", "-rf", tmp.toString()));
    }

    // ------------------------------------------------------------------

    static String sha(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest(data)) hex.append(String.format("%02x", b));
        return hex.substring(0, 16);
    }

    static void exec(List<String> cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).inheritIO().start();
        if (p.waitFor() != 0) throw new IOException("failed: " + String.join(" ", cmd));
    }
}
