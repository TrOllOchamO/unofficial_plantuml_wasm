// PROVENANCE: in-house harness (reliable pixel comparison). Category: HARNESS (debug).
// Source-launch: `java tests/PngDiff.java <ref.png> <ours.png> [x0 y0 x1 y1]`.
//
// Decodes BOTH PNGs via javax.imageio (the JDK's real decoder: handles ct3
// palette, filters, alpha) into raw ARGB, then compares pixel by pixel.
// Avoids the unreliable in-house decoder (palette indices not comparable
// across files). Output: differing pixel count, bbox, per-row histogram, and
// an optional side-by-side dump of the [x0,y0,x1,y1] region (luminance channel).
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.TreeMap;
import javax.imageio.ImageIO;

public final class PngDiff {
    static int lum(int argb) {
        int r = (argb >> 16) & 0xff, g = (argb >> 8) & 0xff, b = argb & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    public static void main(String[] a) throws Exception {
        BufferedImage r = ImageIO.read(new File(a[0]));
        BufferedImage o = ImageIO.read(new File(a[1]));
        if (r.getWidth() != o.getWidth() || r.getHeight() != o.getHeight()) {
            System.out.printf("DIM ref %dx%d vs ours %dx%d%n",
                    r.getWidth(), r.getHeight(), o.getWidth(), o.getHeight());
            // Overlap (top-left) diff + report whether the LARGER image's extra
            // rows/cols are all background (== a trailing-margin crop difference).
            int ow = Math.min(r.getWidth(), o.getWidth()), oh = Math.min(r.getHeight(), o.getHeight());
            int od = 0;
            for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++)
                if ((r.getRGB(x, y) & 0xffffff) != (o.getRGB(x, y) & 0xffffff)) od++;
            System.out.printf("  overlap %dx%d : %d px differ%n", ow, oh, od);
            BufferedImage big = o.getWidth() * o.getHeight() >= r.getWidth() * r.getHeight() ? o : r;
            int bg = big.getRGB(0, 0) & 0xffffff;
            StringBuilder ex = new StringBuilder();
            for (int x = ow; x < big.getWidth(); x++) { int nb = 0; for (int y = 0; y < big.getHeight(); y++) if ((big.getRGB(x, y) & 0xffffff) != bg) nb++; ex.append(" col").append(x).append("=").append(nb).append("nonbg"); }
            for (int y = oh; y < big.getHeight(); y++) { int nb = 0; for (int x = 0; x < big.getWidth(); x++) if ((big.getRGB(x, y) & 0xffffff) != bg) nb++; ex.append(" row").append(y).append("=").append(nb).append("nonbg"); }
            System.out.println("  larger-image extra" + (o.getWidth()*o.getHeight()>=r.getWidth()*r.getHeight()?"(OURS)":"(REF)") + ":" + ex);
            // Offset test : does shifting OURS by (dx,dy) minimise the diff? A clean
            // minimum at a nonzero offset = a pure translation (widget shift).
            int bestDx = 0, bestDy = 0, bestN = Integer.MAX_VALUE;
            for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
                int nd = 0, cnt = 0;
                for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
                    int ox = x + dx, oy = y + dy;
                    if (ox < 0 || oy < 0 || ox >= o.getWidth() || oy >= o.getHeight()) continue;
                    cnt++;
                    if ((r.getRGB(x, y) & 0xffffff) != (o.getRGB(ox, oy) & 0xffffff)) nd++;
                }
                if (nd < bestN) { bestN = nd; bestDx = dx; bestDy = dy; }
            }
            System.out.printf("  best OURS shift (dx=%d,dy=%d) -> %d px differ (vs %d at 0,0)%n",
                    bestDx, bestDy, bestN, od);
            return;
        }
        int W = r.getWidth(), H = r.getHeight();
        int n = 0, maxd = 0, minx = W, miny = H, maxx = -1, maxy = -1;
        TreeMap<Integer, Integer> byRow = new TreeMap<>();
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int pr = r.getRGB(x, y) & 0xffffff, po = o.getRGB(x, y) & 0xffffff;
                if (pr != po) {
                    n++;
                    int d = Math.abs(lum(pr) - lum(po));
                    if (d > maxd) maxd = d;
                    if (x < minx) minx = x; if (x > maxx) maxx = x;
                    if (y < miny) miny = y; if (y > maxy) maxy = y;
                    byRow.merge(y, 1, Integer::sum);
                }
            }
        }
        if (n == 0) { System.out.println("IDENTICAL (ARGB)"); return; }
        System.out.printf("%d px diff, maxLumDelta=%d, bbox x[%d..%d] y[%d..%d]%n",
                n, maxd, minx, maxx, miny, maxy);
        StringBuilder sb = new StringBuilder("rows (y:count): ");
        int shown = 0;
        for (var e : byRow.entrySet()) { if (shown++ < 12) sb.append(e.getKey()).append(":").append(e.getValue()).append(" "); }
        System.out.println(sb);
        if (a.length >= 6) {
            int x0 = Integer.parseInt(a[2]), y0 = Integer.parseInt(a[3]),
                x1 = Integer.parseInt(a[4]), y1 = Integer.parseInt(a[5]);
            for (int y = y0; y < y1; y++) {
                StringBuilder R = new StringBuilder("R "), O = new StringBuilder("O ");
                for (int x = x0; x < x1; x++) {
                    R.append(String.format("%3d ", lum(r.getRGB(x, y) & 0xffffff)));
                    O.append(String.format("%3d ", lum(o.getRGB(x, y) & 0xffffff)));
                }
                System.out.println(R); System.out.println(O); System.out.println();
            }
        }
    }
}
