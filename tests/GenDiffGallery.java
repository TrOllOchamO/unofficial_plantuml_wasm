// PROVENANCE: in-house tool (visual preview of PNG divergences). Category: HARNESS.
// Source-launch: `java tests/GenDiffGallery.java`
//
// Walks tests/refs/<fam>/png/*.png, compares to tests/ours/<fam>/png/, and
// for each NON byte-identical PNG produces a side-by-side REF | OURS | DIFF
// image (differing pixels highlighted, intensity ~ gap) under
// target/gallery/png-diffs/<fam>-<name>.png, plus an all-png-diffs.png index
// stacking every comparison. Decoding via javax.imageio (reliable). Assumes
// tests/ours is populated (IMAGES=1 FORMAT=png java tests/GenOurs.java <fam>).
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

public final class GenDiffGallery {

    static BufferedImage diffPanel(BufferedImage r, BufferedImage o) {
        int W = Math.max(r.getWidth(), o.getWidth()), H = Math.max(r.getHeight(), o.getHeight());
        BufferedImage d = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = d.createGraphics();
        g.setColor(Color.WHITE); g.fillRect(0, 0, W, H); g.dispose();
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                boolean inR = x < r.getWidth() && y < r.getHeight();
                boolean inO = x < o.getWidth() && y < o.getHeight();
                int pr = inR ? (r.getRGB(x, y) & 0xffffff) : -1;
                int po = inO ? (o.getRGB(x, y) & 0xffffff) : -2;
                if (pr != po) {
                    // red = present on the OURS side not REF, or a large gap; else magenta
                    d.setRGB(x, y, 0xE00000);
                } else if (pr != 0xFFFFFF && pr >= 0) {
                    d.setRGB(x, y, 0xE8E8E8); // shared content in light gray for context
                }
            }
        }
        return d;
    }

    static BufferedImage label(String s, int w) {
        BufferedImage b = new BufferedImage(w, 18, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(new Color(0x22, 0x22, 0x22)); g.fillRect(0, 0, w, 18);
        g.setColor(Color.WHITE); g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.drawString(s, 4, 14); g.dispose();
        return b;
    }

    static BufferedImage row(String name, BufferedImage r, BufferedImage o, BufferedImage d) {
        int gap = 12;
        int h = Math.max(Math.max(r.getHeight(), o.getHeight()), d.getHeight()) + 20;
        int w = r.getWidth() + o.getWidth() + d.getWidth() + gap * 4;
        BufferedImage row = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = row.createGraphics();
        g.setColor(new Color(0xF4, 0xF4, 0xF4)); g.fillRect(0, 0, w, h);
        int x = gap;
        g.drawImage(label("REF " + name, r.getWidth()), x, 0, null);
        g.drawImage(r, x, 18, null); x += r.getWidth() + gap;
        g.drawImage(label("OURS", o.getWidth()), x, 0, null);
        g.drawImage(o, x, 18, null); x += o.getWidth() + gap;
        g.drawImage(label("DIFF (red)", d.getWidth()), x, 0, null);
        g.drawImage(d, x, 18, null);
        g.dispose();
        return row;
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of("target/gallery/png-diffs");
        Files.createDirectories(out);
        List<BufferedImage> rows = new ArrayList<>();
        List<String> made = new ArrayList<>();
        try (var fams = Files.newDirectoryStream(Path.of("tests/refs"))) {
            for (Path fam : fams) {
                Path refPng = fam.resolve("png");
                if (!Files.isDirectory(refPng)) continue;
                String famName = fam.getFileName().toString();
                try (var files = Files.newDirectoryStream(refPng, "*.png")) {
                    List<Path> sorted = new ArrayList<>();
                    files.forEach(sorted::add);
                    sorted.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
                    for (Path ref : sorted) {
                        String n = ref.getFileName().toString();
                        Path ours = Path.of("tests/ours", famName, "png", n);
                        if (!Files.exists(ours)) continue;
                        if (Files.mismatch(ref, ours) < 0) continue; // byte-identical
                        BufferedImage r = ImageIO.read(ref.toFile());
                        BufferedImage o = ImageIO.read(ours.toFile());
                        if (r == null || o == null) continue;
                        BufferedImage d = diffPanel(r, o);
                        BufferedImage rowImg = row(famName + "/" + n.replace(".png", ""), r, o, d);
                        String base = famName + "-" + n;
                        ImageIO.write(rowImg, "png", new File(out.toFile(), base));
                        rows.add(rowImg);
                        made.add(base);
                    }
                }
            }
        }
        if (!rows.isEmpty()) {
            int w = 0, h = 0;
            for (BufferedImage b : rows) { w = Math.max(w, b.getWidth()); h += b.getHeight() + 8; }
            BufferedImage all = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = all.createGraphics();
            g.setColor(new Color(0xDD, 0xDD, 0xDD)); g.fillRect(0, 0, w, h);
            int y = 0;
            for (BufferedImage b : rows) { g.drawImage(b, 0, y, null); y += b.getHeight() + 8; }
            g.dispose();
            ImageIO.write(all, "png", new File(out.toFile(), "all-png-diffs.png"));
        }
        System.out.println("gallery: " + made.size() + " diffs -> " + out);
        for (String m : made) System.out.println("  " + m);
        System.out.println("  all-png-diffs.png");
    }
}
