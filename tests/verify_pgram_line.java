// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS (outside WASM), byte proof of the PNG OBLIQUE-LINE FAST PATH.
//
// Confronts our PgramAA.fillPgram (port of MaskFill.FillAAPgram) with the
// REAL Java2D render of g.draw(Line2D), which takes
// PixelToParallelogramConverter.drawGeneralLine -> fillParallelogram
// (= FillAAPgram). The harness reproduces drawGeneralLine VERBATIM
// (transform endpoints, normalize STROKE_NORMALIZE, transformed linewidth
// via perp unit vector, udx/udy, px/py, CAP handling).
//
// AA ON + STROKE_NORMALIZE. OPAQUE WHITE ink => alpha == coverage.
//
//   javac -d /tmp/mv src/main/java/org/plantumlwasm/shim/sun_java2d/marlin/*.java
//   javac -cp /tmp/mv -d /tmp/mv tests/verify_pgram_line.java
//   java  -cp /tmp/mv verify_pgram_line
import org.plantumlwasm.shim.sun_java2d.marlin.PgramAA;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_pgram_line {
    static int W = 160, H = 160;

    // STROKE_NORMALIZE params (PixelToParallelogramConverter makeConverter, AA path):
    static final double normPosition = 0.499, minPenSize = 1.0/8.0;
    static final double normRoundingBias = 0.5 - normPosition;
    static double normalize(double v) { return Math.floor(v + normRoundingBias) + normPosition; }
    static double len(double x, double y) {
        return (x == 0) ? Math.abs(y) : ((y == 0) ? Math.abs(x) : Math.sqrt(x*x + y*y));
    }

    static byte[] realDrawLine(double x1,double y1,double x2,double y2, AffineTransform at,
                               BasicStroke bs) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (at != null) g.transform(at);
        g.setStroke(bs);
        g.setColor(new Color(255,255,255,255));
        g.draw(new Line2D.Double(x1,y1,x2,y2));
        g.dispose();
        return alpha(bi);
    }
    static byte[] alpha(BufferedImage bi) {
        byte[] m = new byte[W*H];
        for (int y=0;y<H;y++) for (int x=0;x<W;x++) m[y*W+x]=(byte)((bi.getRGB(x,y)>>>24)&0xff);
        return m;
    }

    // Reproduces drawGeneralLine VERBATIM (CAP_BUTT/CAP_SQUARE, no dash, no round).
    static byte[] mineDrawLine(double ux1,double uy1,double ux2,double uy2,
                               AffineTransform txform, double lw, int cap) {
        if (txform == null) txform = new AffineTransform();
        double dx = ux2 - ux1, dy = uy2 - uy1; // user-space, for perp linewidth
        // transform endpoints (TRANSLATESCALE / GENERIC)
        double[] coords = {ux1,uy1,ux2,uy2};
        txform.transform(coords,0,coords,0,2);
        double x1=coords[0], y1=coords[1], x2=coords[2], y2=coords[3];
        // STROKE_NORMALIZE (strokeHint != PURE), strokeState != THIN here (lw given)
        x1=normalize(x1); y1=normalize(y1); x2=normalize(x2); y2=normalize(y2);
        // transformed linewidth (transformState >= TRANSLATESCALE)
        double ulen = len(dx,dy);
        if (ulen == 0) { dx = ulen = 1; }
        double[] uv = { dy/ulen, -dx/ulen };
        txform.deltaTransform(uv,0,uv,0,1);
        lw *= len(uv[0], uv[1]);
        lw = Math.max(lw, minPenSize);
        dx = x2 - x1; dy = y2 - y1;
        double dlen = len(dx,dy);
        double udx, udy;
        if (dlen == 0) {
            if (cap == BasicStroke.CAP_BUTT) return new byte[W*H];
            udx = lw; udy = 0;
        } else { udx = lw*dx/dlen; udy = lw*dy/dlen; }
        double px = x1 + udy/2.0, py = y1 - udx/2.0;
        if (cap == BasicStroke.CAP_SQUARE) {
            px -= udx/2.0; py -= udy/2.0; dx += udx; dy += udy;
        }
        // fillParallelogram(px,py, -udy, udx, dx, dy)
        byte[] mask = new byte[W*H];
        PgramAA.fillPgram(px,py, -udy, udx, dx, dy, mask, W, H, null);
        return mask;
    }

    static int diff(String name, byte[] a, byte[] b) {
        int n=0,mx=0;
        for (int i=0;i<a.length;i++){int d=Math.abs((a[i]&0xff)-(b[i]&0xff)); if(d!=0)n++; if(d>mx)mx=d;}
        System.out.printf("%-46s diffPixels=%d maxDelta=%d%n", name, n, mx);
        if (n>0 && n<=40) {
            // print where the diffs are
            for (int i=0;i<a.length;i++){int d=Math.abs((a[i]&0xff)-(b[i]&0xff)); if(d!=0){
                int x=i%W,y=i/W; System.out.printf("    (%d,%d) jdk=%d ours=%d%n",x,y,a[i]&0xff,b[i]&0xff);
            }}
        }
        return n;
    }

    public static void main(String[] args) {
        int t=0;
        AffineTransform id = null;
        AffineTransform s = AffineTransform.getScaleInstance(1.0,1.0); // PlantUML PNG = identity device scale typically
        BasicStroke butt1 = new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER);
        BasicStroke butt2 = new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER);
        BasicStroke sq1 = new BasicStroke(1f, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER);

        // Oblique fine lines (arrow `->(n)` shaft is thin, CAP_BUTT)
        double[][] lines = {
            {20, 20, 100, 60},   // shallow slope
            {20, 100, 80, 30},   // up slope
            {30.5, 40.5, 110.5, 90.5}, // fractional
            {25, 75.43, 95, 75.43},   // near-horizontal (sub-pixel y) -- arrow shaft
            {40, 30, 42, 110},   // steep
            {35.2, 22.7, 88.9, 77.1}, // generic fractional diag
            {50, 50, 110, 51},   // almost horizontal, 1px drop
            {50, 50, 51, 110},   // almost vertical
        };
        for (double[] l : lines) {
            String tag = String.format("(%.2f,%.2f)->(%.2f,%.2f)", l[0],l[1],l[2],l[3]);
            t += diff("butt lw1 "+tag, realDrawLine(l[0],l[1],l[2],l[3],id,butt1),
                                       mineDrawLine(l[0],l[1],l[2],l[3],id,1.0,BasicStroke.CAP_BUTT));
            t += diff("butt lw2 "+tag, realDrawLine(l[0],l[1],l[2],l[3],id,butt2),
                                       mineDrawLine(l[0],l[1],l[2],l[3],id,2.0,BasicStroke.CAP_BUTT));
        }
        // square cap oblique
        for (double[] l : lines) {
            String tag = String.format("(%.2f,%.2f)->(%.2f,%.2f)", l[0],l[1],l[2],l[3]);
            t += diff("sqr  lw1 "+tag, realDrawLine(l[0],l[1],l[2],l[3],id,sq1),
                                       mineDrawLine(l[0],l[1],l[2],l[3],id,1.0,BasicStroke.CAP_SQUARE));
        }

        System.out.println(t==0
            ? "RESULT: 0 alpha-mask diffs vs JDK draw(Line2D) fast-path, BYTE-IDENTICAL"
            : "RESULT: "+t+" total diff pixels");
        if (t!=0) System.exit(1);
    }
}
