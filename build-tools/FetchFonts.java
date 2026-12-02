// PROVENANCE: in-house tool.
// Category: GLUE (build). Source-launch from the root:
//   java build-tools/FetchFonts.java
//
// Fetches the DejaVu 2.37-8 fonts (Ubuntu fonts-dejavu packages, sha256 PINNED)
// into .cache/build/fonts/ (pure build input, outside src/). These are EXACTLY
// the bytes the PlantUML server uses (Ubuntu/Debian base) -> byte-identical to
// the reference rendering (the upstream DejaVu releases and the Debian .deb
// DIFFER; the Ubuntu variant is the one needed). Only the 12 actually compiled
// faces are KEPT.
//
// CACHE: skip when the marker .ttf are present; downloaded .deb stay in
// build-tools/dl/. .deb extraction via system `ar` + `tar` (data.tar.zst
// => zstd required, same pattern as tests/ApiByteCases).

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;

public final class FetchFonts {

    static final Path DEST = Path.of(".cache/build/fonts");
    static final Path DL = Path.of("build-tools/dl");
    static final String BASE = "http://archive.ubuntu.com/ubuntu/pool/main/f/fonts-dejavu";
    static final String VERSION = "2.37-8";

    static final String[][] DEBS = {
        {"core",  "40049660c194f3b8a2541fc7369efebb10e9f94bdac836a2f38fafedd10fa73a"},
        {"mono",  "8a599d6553307db7ecb795d2f0e5a301e03234afc75c7358b0ba43466454c89a"},
        {"extra", "5502e5ccc416683e5251dc105b37be31158bc2e02133221e56524ea2a8e426fe"},
    };

    /** The 12 compiled faces (the .deb also bring Condensed/Math/ExtraLight,
     *  unused; otherwise FontDataGenerator --all would generate extra classes). */
    static final Set<String> KEEP = Set.of(
        "DejaVuSans", "DejaVuSans-Bold", "DejaVuSans-Oblique", "DejaVuSans-BoldOblique",
        "DejaVuSansMono", "DejaVuSansMono-Bold", "DejaVuSansMono-Oblique", "DejaVuSansMono-BoldOblique",
        "DejaVuSerif", "DejaVuSerif-Bold", "DejaVuSerif-Italic", "DejaVuSerif-BoldItalic");

    public static void main(String[] args) throws Exception {
        Files.createDirectories(DEST);
        Files.createDirectories(DL);

        // cache: nothing to do when the markers (1 per package) are there
        if (Files.exists(DEST.resolve("DejaVuSans.ttf"))
                && Files.exists(DEST.resolve("DejaVuSansMono.ttf"))
                && Files.exists(DEST.resolve("DejaVuSerif.ttf"))) {
            return;
        }

        for (String[] d : DEBS) fetchDeb(d[0], d[1]);

        long n;
        try (var s = Files.list(DEST)) { n = s.filter(p -> p.toString().endsWith(".ttf")).count(); }
        System.out.println("fetch-fonts: DejaVu " + VERSION + " (Ubuntu fonts-dejavu) -> " + DEST + " (" + n + " .ttf)");
    }

    static void fetchDeb(String pkg, String sha256) throws Exception {
        String name = "fonts-dejavu-" + pkg + "_" + VERSION + "_all.deb";
        Path deb = DL.resolve(name);
        // Downloaded into a temporary file that takes the final name once
        // checked: an interrupted download leaves no partial .deb behind.
        Path from = deb;
        if (!Files.exists(deb)) {
            from = Files.createTempFile(DL, name, ".part");
            try (InputStream in = java.net.URI.create(BASE + "/" + name).toURL().openStream()) {
                Files.copy(in, from, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest(Files.readAllBytes(from))) hex.append(String.format("%02x", b));
        if (!sha256.contentEquals(hex)) {
            if (from != deb) Files.deleteIfExists(from);
            System.err.println("fetch-fonts: sha256 mismatch " + from + " (expected " + sha256 + ", got " + hex + ")"
                    + (from == deb ? ": delete it to fetch it again" : ""));
            System.exit(1);
        }
        if (from != deb) Files.move(from, deb, StandardCopyOption.ATOMIC_MOVE);
        Path tmp = Files.createTempDirectory("fonts-dejavu-" + pkg);
        exec(List.of("ar", "x", deb.toAbsolutePath().toString()), tmp);
        exec(List.of("sh", "-c", "tar xf data.tar.*"), tmp);   // .xz/.zst depending on the .deb
        try (var s = Files.walk(tmp)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String f = p.getFileName().toString();
                if (f.endsWith(".ttf") && KEEP.contains(f.substring(0, f.length() - 4))) {
                    Files.copy(p, DEST.resolve(f), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    static void exec(List<String> cmd, Path cwd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
        if (cwd != null) pb.directory(cwd.toFile());
        int rc = pb.start().waitFor();
        if (rc != 0) { System.err.println("failed: " + String.join(" ", cmd) + " (rc=" + rc + ")"); System.exit(rc); }
    }
}
