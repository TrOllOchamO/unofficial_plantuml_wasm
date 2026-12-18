// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS: reproduces the png-023/024 divergence (`newpage` separator):
// thin dashed hline at fractional bounds, real JDK vs our pipeline
// (MarlinStroke -> MarlinRasterizer, like RasterGraphics2D.strokeMarlin).
// Exact geometry of sequence-diagram-024 (byte-identical SVG):
//   line (24.5244, 75.4297) -> (133.248, 75.4297)
//   BasicStroke(0.5f, CAP_BUTT, JOIN_MITER, 10, {2,2}, 0), AA ON.
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke;
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinRasterizer;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_newpage {
    static final int W = 162, H = 100;
    static Shape CLIP = null;

    static int[] real(Shape s, BasicStroke bs) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE);
        g.setColor(Color.WHITE);
        g.setStroke(bs);
        if (CLIP != null) g.clip(CLIP);
        g.draw(s);
        g.dispose();
        int[] m = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) m[y * W + x] = (bi.getRGB(x, y) >>> 24) & 0xff;
        return m;
    }

    static int[] mine(Shape s, BasicStroke bs) {
        Path2D.Double contour = MarlinStroke.stroke(s, null, bs.getLineWidth(),
                bs.getEndCap(), bs.getLineJoin(), bs.getMiterLimit(),
                bs.getDashArray(), bs.getDashPhase(), false);
        byte[] mask = new byte[W * H];
        MarlinRasterizer.rasterize(contour.getPathIterator(null), Path2D.WIND_NON_ZERO, mask, W, H, false);
        int[] m = new int[W * H];
        for (int i = 0; i < m.length; i++) m[i] = mask[i] & 0xff;
        return m;
    }

    static void row(String tag, int[] m, int y, int x0, int x1) {
        StringBuilder b = new StringBuilder(String.format("%-5s y=%d : ", tag, y));
        for (int x = x0; x <= x1; x++) b.append(String.format("%02x ", m[y * W + x]));
        System.out.println(b);
    }

    public static void main(String[] args) {
        Shape line = new Line2D.Double(24.5244, 75.4297, 133.248, 75.4297);
        BasicStroke bs = new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                new float[]{2f, 2f}, 0f);
        if (args.length > 0 && args[0].equals("clip"))
            CLIP = new Rectangle2D.Double(24.5244, 75.4297 - 10, 133.248 - 24.5244, 20);
        int[] r = real(line, bs), o = mine(line, bs);
        int diffs = 0;
        for (int i = 0; i < r.length; i++) if (r[i] != o[i]) diffs++;
        System.out.println("diffs = " + diffs + " px");
        for (int y = 74; y <= 76; y++) { row("jdk", r, y, 22, 36); row("ours", o, y, 22, 36); }
        for (int y = 74; y <= 76; y++) { row("jdk", r, y, 128, 140); row("ours", o, y, 128, 140); }
    }
}
