// PROVENANCE: in-house tool. Category: GLUE (dev). Source-launch from the root:
//   java build-tools/FetchEmojiSet.java <fluent|twemoji|openmoji>
//
// Downloads a FREE EMOJI SET and NORMALIZES it into build-tools/emoji-sets/
// <set>/ under the contract EmojiDataGenerator expects: files named
// `<lowercase-hex-codepoint>.svg` (FLAT SVG fragments, 36x36 coordinate
// system like Twemoji) + an `emoji.txt` (shortcut->codepoint map, copied from
// the PlantUML jar, independent of the artwork). Then: `-Dfeature.emoji.set=<set>`.
//
// PARSER COMPATIBILITY WARNING: the default parser (`SvgNanoParser`) only
// handles flat shapes (path/circle/ellipse/g/transform), NO gradients or
// masks, and ignores the `viewBox` (scale 36 assumed), hence the rescale.
//   - fluent   (MIT, Flat)   : 32x32 -> the freest set that renders faithfully.
//   - twemoji  (CC-BY 4.0)   : 36x36 -> the jar's default (byte-identical).
//   - openmoji (CC-BY-SA)    : 72x72 -> faithful after rescale.
// GRADIENT sets (Noto, Blobmoji): NOT OFFERED. The SAX machinery exists
// (feature.emoji.parser=auto routes to SvgSaxParser, see MANIFEST
// emoji-sax-parser) but RADIAL gradients, 50% of the Noto files, are
// FLATTENED to the first stop's color (the CLI's own behavior): output
// judged unfaithful to the artwork, option discarded (2026-07-22).

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FetchEmojiSet {

    static final Path SETS = Path.of("build-tools/emoji-sets");

    public static void main(String[] args) throws Exception {
        String set = args.length > 0 ? args[0] : "";
        String repo = null, url = null, glob = null, rename;
        int native_;
        switch (set) {
            case "fluent":
                repo = "https://github.com/microsoft/fluentui-emoji.git"; native_ = 32; rename = "fluent"; break;
            case "twemoji":
                url = "https://github.com/jdecked/twemoji/archive/refs/tags/v15.1.0.tar.gz";
                glob = "assets/svg"; native_ = 36; rename = "lower"; break;
            case "openmoji":
                url = "https://github.com/hfg-gmuend/openmoji/releases/download/15.1.0/openmoji-svg-color.zip";
                glob = ""; native_ = 72; rename = "lower"; break;
            default:
                System.err.println("usage: FetchEmojiSet <fluent|twemoji|openmoji>");
                System.err.println("  fluent = MIT + flat (recommended: the freest set that renders faithfully).");
                System.err.println("  (project default = the jar's Twemoji, byte-identical: no fetch needed)");
                System.exit(2); return;
        }

        Path tmp = Files.createTempDirectory("emoji-" + set);
        Path src = tmp.resolve("x"); Files.createDirectories(src);
        try {
            if (repo != null) {
                System.out.println("[fetch-emoji-set] " + set + " <- " + repo + " (git sparse)");
                exec(List.of("git", "clone", "--depth", "1", "--filter=blob:none", "--sparse", repo, src.toString()), null);
                exec(List.of("git", "sparse-checkout", "set", "--no-cone",
                        "/assets/*/metadata.json", "/assets/*/Flat/*.svg", "/assets/*/Default/Flat/*.svg"), src);
            } else {
                System.out.println("[fetch-emoji-set] " + set + " <- " + url);
                Path dl = tmp.resolve("dl");
                try (InputStream in = java.net.URI.create(url).toURL().openStream()) {
                    Files.copy(in, dl, StandardCopyOption.REPLACE_EXISTING);
                }
                if (url.endsWith(".zip")) unzip(dl, src);
                else exec(List.of("tar", "-xzf", dl.toString(), "-C", src.toString()), null);
            }

            Path out = SETS.resolve(set);
            if (Files.exists(out)) deleteRecursive(out);
            Files.createDirectories(out);

            copyEmojiTxt(out);

            double f = 36.0 / native_;
            String scale = Math.abs(f - 1.0) < 1e-9 ? "" : trimNum(String.format(java.util.Locale.ROOT, "%.6f", f));
            int n = "fluent".equals(rename) ? normalizeFluent(src, out, scale)
                                            : normalizeGlob(src, out, glob, scale);
            System.out.println("[fetch-emoji-set] " + n + " emoji normalized -> " + out + "/ (rescale "
                    + native_ + "->36, factor " + (scale.isEmpty() ? "1" : scale) + ")");
            System.out.println("[fetch-emoji-set] OK. Build: add feature.emoji.set=" + set + " to a build configuration, then make build CONFIG=<it>");
        } finally {
            deleteRecursive(tmp);
        }
    }

    // --- normalization -------------------------------------------------------

    static final Pattern CP = Pattern.compile("[0-9a-f]+(-[0-9a-f]+)*");

    /** "Flat" SVG body: strips the xml decl / comments / <svg ...> and
     *  </svg> tags, trims; wraps in <g transform="scale(F)"> when rescaling. */
    static String fragment(Path svg, String scale) throws IOException {
        String body = Files.readString(svg, StandardCharsets.UTF_8);
        body = body.replaceAll("(?s)<\\?xml.*?\\?>", "");
        body = body.replaceAll("(?s)<!--.*?-->", "");
        body = body.replaceFirst("(?s)<svg\\b.*?>", "");
        body = body.replaceAll("(?s)</svg\\s*>", "").trim();
        return scale.isEmpty() ? body : "<g transform=\"scale(" + scale + ")\">" + body + "</g>";
    }

    static int emit(String cp, Path svg, Path out, String scale) throws IOException {
        cp = cp.trim().toLowerCase(java.util.Locale.ROOT).replace(" ", "-").replace("_", "-");
        if (!CP.matcher(cp).matches()) return 0;
        Files.writeString(out.resolve(cp + ".svg"), fragment(svg, scale), StandardCharsets.UTF_8);
        return 1;
    }

    /** fluent: mapping via metadata.json ("unicode" field, space-separated hex). */
    static int normalizeFluent(Path root, Path out, String scale) throws IOException {
        int n = 0;
        List<Path> metas = walkMatching(root, p -> p.getFileName().toString().equals("metadata.json"));
        Pattern uni = Pattern.compile("\"unicode\"\\s*:\\s*\"([^\"]*)\"");
        for (Path md : metas) {
            Matcher m = uni.matcher(Files.readString(md, StandardCharsets.UTF_8));
            if (!m.find()) continue;
            String cp = m.group(1);
            Path base = md.getParent();
            List<Path> cand = walkMatching(base.resolve("Flat"), p -> p.toString().endsWith(".svg"));
            if (cand.isEmpty()) cand = walkMatching(base.resolve("Default").resolve("Flat"), p -> p.toString().endsWith(".svg"));
            if (!cp.isEmpty() && !cand.isEmpty()) n += emit(cp, cand.get(0), out, scale);
        }
        return n;
    }

    /** twemoji/openmoji: file name = codepoint (stem). */
    static int normalizeGlob(Path root, Path out, String glob, String scale) throws IOException {
        int n = 0;
        List<Path> files = glob.isEmpty()
                ? walkMatching(root, p -> p.toString().endsWith(".svg"))
                : walkMatching(root, p -> p.toString().endsWith(".svg") && p.getParent() != null
                        && p.getParent().toString().replace('\\', '/').endsWith(glob));
        if (files.isEmpty()) files = walkMatching(root, p -> p.toString().endsWith(".svg"));
        for (Path svg : files) {
            String stem = svg.getFileName().toString();
            stem = stem.substring(0, stem.length() - 4);
            n += emit(stem, svg, out, scale);
        }
        return n;
    }

    // --- utilities -----------------------------------------------------------

    /** emoji.txt (shortcut->codepoint) from the patched or pristine jar. */
    static void copyEmojiTxt(Path out) throws Exception {
        Path jar = Path.of(".cache/build/plantuml-patched.jar");
        if (!Files.exists(jar)) {
            // Any pristine m2 version (the fallback used to hardcode 1.2026.2
            // and silently miss once the pin moved to 1.2026.6).
            Path base = Path.of(System.getProperty("user.home"),
                    ".m2/repository/net/sourceforge/plantuml/plantuml");
            jar = null;
            if (Files.isDirectory(base)) {
                try (var vs = Files.newDirectoryStream(base)) {
                    for (Path v : vs)
                        try (var s = Files.newDirectoryStream(v, "plantuml-*.jar")) {
                            for (Path p : s) if (jar == null || p.toString().compareTo(jar.toString()) > 0) jar = p;
                        } catch (IOException ignored) {}
                }
            }
        }
        if (jar == null || !Files.exists(jar))
            throw new IOException("no PlantUML jar found (.cache/build/plantuml-patched.jar or ~/.m2): "
                    + "emoji.txt cannot be extracted - build once or fetch the jar first");
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(jar.toFile())) {
            java.util.zip.ZipEntry e = zf.getEntry("net/sourceforge/plantuml/emoji/data/emoji.txt");
            if (e == null) return;
            try (InputStream in = zf.getInputStream(e)) {
                byte[] data = in.readAllBytes();
                Files.write(out.resolve("emoji.txt"), data);
                long lines = new String(data, StandardCharsets.UTF_8).lines().count();
                System.out.println("[fetch-emoji-set] emoji.txt copied from the jar (" + lines + " shortcuts)");
            }
        }
    }

    static List<Path> walkMatching(Path root, java.util.function.Predicate<Path> pred) throws IOException {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        try (var s = Files.walk(root)) { s.filter(Files::isRegularFile).filter(pred).forEach(out::add); }
        out.sort(java.util.Comparator.comparing(Path::toString));
        return out;
    }

    static void unzip(Path zip, Path dest) throws IOException {
        try (var zin = new java.util.zip.ZipInputStream(Files.newInputStream(zip))) {
            java.util.zip.ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                Path t = dest.resolve(e.getName()).normalize();
                if (!t.startsWith(dest)) continue;              // zip-slip guard
                Files.createDirectories(t.getParent());
                Files.copy(zin, t, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    static String trimNum(String s) {
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    static void deleteRecursive(Path p) throws IOException {
        if (!Files.exists(p)) return;
        try (var s = Files.walk(p)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> { try { Files.delete(x); } catch (IOException ignored) {} });
        }
    }

    static void exec(List<String> cmd, Path cwd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
        if (cwd != null) pb.directory(cwd.toFile());
        int rc = pb.start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }
}
