// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS (outside WASM), byte proof of the PNG rasterizer: confronts the alpha
// mask of the PORTED Marlin Renderer (org.plantumlwasm.shim.sun_java2d.marlin)
// with the REAL Java2D render (sun.java2d.marlin.Renderer, the JDK's default
// rasterizer).
//
// Method: render a shape with g.fill/g.draw (AA ON, OPAQUE WHITE ink on a
// transparent background) => each pixel's alpha == Marlin coverage. Compare
// to the alpha mask produced by MarlinRasterizer.rasterize. 0 diff expected
// (docs/formats.md, PNG). Note: FRACTIONAL
// g.fill(java.awt.geom.Rectangle2D) takes a NON-Marlin Java2D fast path
// (documented 1-LSB) => rects are tested via Path2D to stay on the Marlin
// path.
//
// Compile/run (JDK 21+, Marlin = default rasterizer):
//   javac -d /tmp/mv src/main/java/org/plantumlwasm/shim/sun_java2d/marlin/*.java
//   javac -cp /tmp/mv -d /tmp/mv tests/verify_marlin_renderer.java
//   java  -cp /tmp/mv verify_marlin_renderer
// Category: HARNESS (not tied to the wasm render).
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinRasterizer;
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_marlin_renderer {

    static int W = 96, H = 96;

    static byte[] real(Shape s, boolean fill, BasicStroke bs) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE);
        g.setColor(new Color(255, 255, 255, 255));
        if (fill) g.fill(s); else { g.setStroke(bs); g.draw(s); }
        g.dispose();
        byte[] m = new byte[W * H];
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++)
                m[y * W + x] = (byte) ((bi.getRGB(x, y) >>> 24) & 0xff);
        return m;
    }

    static byte[] mine(Shape s, boolean fill, BasicStroke bs) {
        byte[] mask = new byte[W * H];
        PathIterator pi;
        int wr;
        if (fill) {
            pi = s.getPathIterator(null);
            wr = pi.getWindingRule();
        } else {
            // The stroke contour is produced by MarlinStroke
            // then filled by the Renderer. To ISOLATE the Renderer from the
            // FUSED g.draw primitive (fused stroke+raster, which differs from
            // createStrokedShape+fill by ±1 LSB on coverage ties), we compare
            // to the REAL render of the SAME filled contour (cf.
            // `realFillStroke`). That is what this proves: the
            // Renderer == sun.java2d.marlin.Renderer.
            pi = strokeContour(s, bs).getPathIterator(null);
            wr = PathIterator.WIND_NON_ZERO;
        }
        MarlinRasterizer.rasterize(pi, wr, mask, W, H, false);
        return mask;
    }

    static Path2D.Double strokeContour(Shape s, BasicStroke bs) {
        return MarlinStroke.stroke(s, null, bs.getLineWidth(), bs.getEndCap(),
                bs.getLineJoin(), bs.getMiterLimit(), bs.getDashArray(), bs.getDashPhase());
    }

    // For strokes: fill the SAME MarlinStroke contour with the real g.fill
    // (== the JDK's Renderer path), not g.draw (fused primitive, not identical).
    static byte[] realFillStroke(Shape s, BasicStroke bs) {
        return real(strokeContour(s, bs), true, null);
    }

    static Path2D.Double asPath(Shape s) {
        Path2D.Double p = new Path2D.Double();
        p.append(s.getPathIterator(null), false);
        return p;
    }

    static int diff(String name, byte[] a, byte[] b) {
        int n = 0, mx = 0;
        for (int i = 0; i < a.length; i++) {
            int d = Math.abs((a[i] & 0xff) - (b[i] & 0xff));
            if (d != 0) n++;
            if (d > mx) mx = d;
        }
        System.out.printf("%-34s diffPixels=%d maxDelta=%d%n", name, n, mx);
        return n;
    }

    public static void main(String[] args) {
        int t = 0;
        // FILLS (via Path2D to stay on the Marlin path)
        t += diff("fill rect 10.3,12.7,30x20", real(asPath(new Rectangle2D.Double(10.3,12.7,30,20)),true,null),
                                               mine(asPath(new Rectangle2D.Double(10.3,12.7,30,20)),true,null));
        t += diff("fill ellipse 8,8,50x36", real(new Ellipse2D.Double(8,8,50,36),true,null),
                                            mine(new Ellipse2D.Double(8,8,50,36),true,null));
        Path2D.Double tri = new Path2D.Double();
        tri.moveTo(10,70); tri.lineTo(45,12); tri.lineTo(80,66); tri.closePath();
        t += diff("fill triangle", real(tri,true,null), mine(tri,true,null));
        Path2D.Double arrow = new Path2D.Double();
        arrow.moveTo(10,40); arrow.lineTo(60,40); arrow.lineTo(60,34); arrow.lineTo(80,43);
        arrow.lineTo(60,52); arrow.lineTo(60,46); arrow.lineTo(10,46); arrow.closePath();
        t += diff("fill arrow polygon", real(arrow,true,null), mine(arrow,true,null));
        t += diff("fill roundrect .5", real(new RoundRectangle2D.Double(8.5,8.5,50,30,10,10),true,null),
                                       mine(new RoundRectangle2D.Double(8.5,8.5,50,30,10,10),true,null));
        // STROKES: compare the FILLED MarlinStroke contour on both sides
        // (real g.fill vs ported Renderer) to isolate the Renderer from the
        // fused g.draw primitive (cf. strokeContour/realFillStroke).
        Line2D ln = new Line2D.Double(5,5,85,60);
        BasicStroke w1 = new BasicStroke(1f);
        t += diff("stroke line w1", realFillStroke(ln,w1), mine(ln,false,w1));
        BasicStroke dash = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{5f,5f}, 0f);
        Line2D life = new Line2D.Double(40,6,40,90);
        t += diff("stroke dashed lifeline", realFillStroke(life,dash), mine(life,false,dash));
        BasicStroke r2 = new BasicStroke(2f, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER);
        Rectangle2D rb = new Rectangle2D.Double(10,10,50,40);
        t += diff("stroke rect w2 miter", realFillStroke(rb,r2), mine(rb,false,r2));
        BasicStroke rr = new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        Path2D.Double poly = new Path2D.Double();
        poly.moveTo(8,60); poly.lineTo(35,15); poly.lineTo(70,65);
        t += diff("stroke polyline round", realFillStroke(poly,rr), mine(poly,false,rr));

        System.out.println(t == 0
            ? "RESULT: 0 alpha-mask diffs vs sun.java2d.marlin.Renderer, BYTE-IDENTICAL"
            : "RESULT: " + t + " total diff pixels");
        if (t != 0) System.exit(1);
    }
}
