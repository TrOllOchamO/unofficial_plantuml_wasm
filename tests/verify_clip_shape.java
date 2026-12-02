// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS: pins the Graphics2D.clip(Shape) edge rounding at EXACT half-integers.
// The JDK rasterizes the user clip through sun.java2d.pipe.Region, whose four
// edges all go through Region.clipRound (ceil(v - 0.5)). Our
// RasterGraphics2D.clip(Shape) historically rounded the max edges with
// floor(v + 0.5), which is 1px larger exactly at half-integers (jcckit is the
// only jar caller; the chart corpus never hits a half-integer bound, so the
// byte measurement could not catch it). This harness compares, for a grid of
// clip rectangles including half-integer edges, the real JDK coverage of an
// AA-OFF opaque fill against the clipRound formula on all four edges, and
// shows the old max-edge formula diverging.
//
// Run (host JDK): java tests/verify_clip_shape.java
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_clip_shape {
    static final int W = 48, H = 32;

    // VERBATIM sun.java2d.pipe.Region.clipRound (openjdk/jdk25u@jdk-25.0.2-ga),
    // same body as RasterGraphics2D.clipRound.
    static int clipRound(final double coordinate) {
        final double newv = coordinate - 0.5;
        if (newv < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        if (newv > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) Math.ceil(newv);
    }

    /** Real JDK: covered pixel bounds of a full-canvas fill under g.clip(r). */
    static int[] realCoverage(Rectangle2D r) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(Color.WHITE);
        g.clip(r);
        g.fillRect(0, 0, W, H);
        g.dispose();
        int minX = W, minY = H, maxX = -1, maxY = -1;
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++)
                if ((bi.getRGB(x, y) & 0xffffff) != 0) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
        return new int[]{minX, minY, maxX + 1, maxY + 1};   // [x0,y0,x1,y1)
    }

    public static void main(String[] args) {
        double[] edges = {3.0, 3.25, 3.5, 3.75, 4.0, 4.5};
        double[] maxes = {10.0, 10.25, 10.5, 10.75, 11.0, 11.5, 12.5};
        int fail = 0, oldFormulaDiffs = 0;
        for (double x0 : edges) for (double y0 : edges) for (double x1 : maxes) for (double y1 : maxes) {
            Rectangle2D r = new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
            int[] real = realCoverage(r);
            int[] ours = {
                Math.max(0, clipRound(x0)), Math.max(0, clipRound(y0)),
                Math.min(W, clipRound(Math.min((double) W, x1))),
                Math.min(H, clipRound(Math.min((double) H, y1)))};
            int[] old = {ours[0], ours[1],
                (int) Math.min((double) W, Math.floor(x1 + 0.5d)),
                (int) Math.min((double) H, Math.floor(y1 + 0.5d))};
            if (!java.util.Arrays.equals(real, ours)) {
                fail++;
                System.out.println("DIFF clip=" + r + " real=" + java.util.Arrays.toString(real)
                        + " ours=" + java.util.Arrays.toString(ours));
            }
            if (!java.util.Arrays.equals(old, ours)) oldFormulaDiffs++;
        }
        System.out.println("[verify_clip_shape] clipRound-all-edges vs real JDK: "
                + (fail == 0 ? "OK" : fail + " DIFF(S)")
                + " ; old floor(v+0.5) max-edge formula differs on " + oldFormulaDiffs
                + " case(s) (the half-integer class this pins)");
        if (fail > 0) System.exit(1);
    }
}
