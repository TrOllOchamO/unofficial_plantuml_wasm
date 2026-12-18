// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS: pins the GENERAL-transform stroking branch (strokerat) of
// MarlinStroke against the REAL JDK Marlin engine. Upstream
// DMarlinRenderingEngine.strokeTo wraps the stroking pipeline in
// deltaTransformConsumer / inverseDeltaTransformConsumer when the transform is
// NOT a constant multiple of an orthogonal transform (rotation with
// non-uniform scale, shear); the old port silently fell back to scale=1
// without the wrappers. PlantUML's PNG corpus never strokes under such a
// transform, so byte measurement could not see it.
//
// Reference = sun.java2d.pipe.RenderingEngine.getInstance().strokeTo(...,
// normalize=true, antialias=true) - the exact code path RasterGraphics2D
// reproduces (AAShapePipe feeds Marlin through it on the CLI). Both contours
// (real and ours) are rasterized by OUR MarlinRasterizer, so any pixel diff
// is a pure STROKING GEOMETRY divergence. 0 diff required.
// (g.draw is NOT a valid oracle here: for simple shapes like a Line2D it can
// route through special pipes that bypass strokeTo - measured 497 px apart
// from its own engine's strokeTo geometry.)
//
// Run (host JDK):
//   javac --add-exports java.desktop/sun.java2d.pipe=ALL-UNNAMED \
//         --add-exports java.desktop/sun.awt.geom=ALL-UNNAMED \
//         -d /tmp/vss -sourcepath src/main/java:target/generated-sources/upstream \
//         tests/verify_stroke_shear.java
//   java  --add-exports java.desktop/sun.java2d.pipe=ALL-UNNAMED \
//         --add-exports java.desktop/sun.awt.geom=ALL-UNNAMED -cp /tmp/vss verify_stroke_shear
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke;
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinRasterizer;
import sun.java2d.pipe.RenderingEngine;
import java.awt.*;
import java.awt.geom.*;

public class verify_stroke_shear {
    static final int W = 200, H = 160;

    static Path2D.Double realStroke(Shape s, BasicStroke bs, AffineTransform at) {
        final Path2D.Double ref = new Path2D.Double();
        RenderingEngine.getInstance().strokeTo(s, at, bs, false, true, true,
                new sun.awt.geom.PathConsumer2D() {
            public void moveTo(float x, float y) { ref.moveTo(x, y); }
            public void lineTo(float x, float y) { ref.lineTo(x, y); }
            public void quadTo(float x1, float y1, float x2, float y2) { ref.quadTo(x1, y1, x2, y2); }
            public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) { ref.curveTo(x1, y1, x2, y2, x3, y3); }
            public void closePath() { ref.closePath(); }
            public void pathDone() {}
            public long getNativeConsumer() { return 0; }
        });
        return ref;
    }

    static int[] raster(Path2D.Double contour) {
        byte[] mask = new byte[W * H];
        MarlinRasterizer.rasterize(contour.getPathIterator(null), Path2D.WIND_NON_ZERO, mask, W, H, false);
        int[] m = new int[W * H];
        for (int i = 0; i < m.length; i++) m[i] = mask[i] & 0xff;
        return m;
    }

    static int check(String tag, Shape s, BasicStroke bs, AffineTransform at) {
        int[] r = raster(realStroke(s, bs, at));
        // The public strokeTo API hands the reference geometry to a FLOAT
        // consumer; quantize ours to float too so the comparison is at equal
        // precision (a real branch regression shows up as hundreds of px,
        // not the odd float-rounding +-1).
        int[] o = raster(new Path2D.Double(new Path2D.Float(
                MarlinStroke.stroke(s, at, bs.getLineWidth(),
                bs.getEndCap(), bs.getLineJoin(), bs.getMiterLimit(),
                bs.getDashArray(), bs.getDashPhase(), false))));
        int diffs = 0, maxd = 0;
        for (int i = 0; i < r.length; i++) {
            int d = Math.abs(r[i] - o[i]);
            if (d != 0) diffs++;
            if (d > maxd) maxd = d;
        }
        System.out.println("[verify_stroke_shear] " + tag + " : " + diffs + " px diff (max delta " + maxd + ")");
        return diffs;
    }

    public static void main(String[] args) {
        Shape line = new Line2D.Double(20.3, 40.7, 160.6, 90.2);
        Shape cubic = new CubicCurve2D.Double(20, 120, 60, 20, 120, 150, 180, 60);
        Path2D.Double poly = new Path2D.Double();   // joins under transform
        poly.moveTo(25.4, 30.2); poly.lineTo(90.7, 55.1); poly.lineTo(60.2, 110.6); poly.lineTo(150.3, 95.4);
        BasicStroke plain = new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f);
        BasicStroke rounds = new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f);
        BasicStroke dashed = new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                new float[]{6f, 4f}, 1.5f);

        // NOT constant-orthogonal: rotation composed with a non-uniform scale,
        // and a plain shear (strokerat branch). Plus an orthogonal control.
        AffineTransform rotNonUniform = new AffineTransform();
        rotNonUniform.translate(30, 10);
        rotNonUniform.rotate(Math.toRadians(23));
        rotNonUniform.scale(1.4, 0.8);
        AffineTransform shear = new AffineTransform(1.0, 0.35, 0.2, 1.0, 10, 5);
        AffineTransform ortho = AffineTransform.getRotateInstance(Math.toRadians(23), 90, 60);

        int total = 0;
        total += check("line/rot+scale     ", line, plain, rotNonUniform);
        total += check("line/shear         ", line, plain, shear);
        total += check("dashed/rot+scale   ", line, dashed, rotNonUniform);
        total += check("dashed/shear       ", line, dashed, shear);
        total += check("cubic/rot+scale    ", cubic, plain, rotNonUniform);
        total += check("cubic/shear        ", cubic, dashed, shear);
        total += check("poly-joins/shear   ", poly, plain, shear);
        total += check("poly-rounds/rot+sc ", poly, rounds, rotNonUniform);
        total += check("ortho control      ", line, plain, ortho);
        System.out.println("[verify_stroke_shear] TOTAL " + (total == 0 ? "OK (0 diff)" : total + " px DIFF"));
        if (total != 0) System.exit(1);
    }
}
