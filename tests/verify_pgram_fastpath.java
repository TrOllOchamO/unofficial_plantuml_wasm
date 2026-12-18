// PROVENANCE: in-house harness (verification vs the host JDK). Category: GLUE (test).
// HARNESS (outside WASM), byte proof of the PNG parallelogram FAST PATH.
//
// Confronts rasterizePgram (port of DMarlinRenderingEngine.getAATileGenerator
// double-overload) with the REAL Java2D render of g.fill(Rectangle2D)/
// g.draw(Rectangle2D), which take the PixelToParallelogramConverter fast path
// (NOT the Marlin path). The harness reproduces fillRectangle/drawRectangle's
// coordinate transformation (corners via the transform matrix + normalize
// STROKE_NORMALIZE).
//
// AA ON + STROKE_NORMALIZE (= SunGraphics2D defaults when only
// KEY_ANTIALIASING is set, the PlantUML case). OPAQUE WHITE ink on
// transparent => alpha == coverage.
//
//   javac -d /tmp/mv src/main/java/org/plantumlwasm/shim/sun_java2d/marlin/*.java
//   javac -cp /tmp/mv -d /tmp/mv tests/verify_pgram_fastpath.java
//   java  -cp /tmp/mv verify_pgram_fastpath
import org.plantumlwasm.shim.sun_java2d.marlin.MarlinRasterizer;
import org.plantumlwasm.shim.sun_java2d.marlin.PgramAA;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

public class verify_pgram_fastpath {
    static int W = 128, H = 128;

    // STROKE_NORMALIZE params (PixelToParallelogramConverter makeConverter):
    // minPenSize=1/8, normPosition=0.499, normRoundingBias=0.5-0.499=0.001.
    static final double normPosition = 0.499, normRoundingBias = 0.001, minPenSize = 1.0/8.0;
    static double normalize(double v) { return Math.floor(v + normRoundingBias) + normPosition; }
    static double len(double x, double y) {
        return (x == 0) ? Math.abs(y) : ((y == 0) ? Math.abs(x) : Math.sqrt(x*x + y*y));
    }

    static byte[] realFill(Rectangle2D r, AffineTransform at) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (at != null) g.transform(at);
        g.setColor(new Color(255,255,255,255));
        g.fill(r);
        g.dispose();
        return alpha(bi);
    }
    static byte[] realDraw(Rectangle2D r, AffineTransform at, BasicStroke bs) {
        BufferedImage bi = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (at != null) g.transform(at);
        g.setStroke(bs);
        g.setColor(new Color(255,255,255,255));
        g.draw(r);
        g.dispose();
        return alpha(bi);
    }
    static byte[] alpha(BufferedImage bi) {
        byte[] m = new byte[W*H];
        for (int y=0;y<H;y++) for (int x=0;x<W;x++) m[y*W+x]=(byte)((bi.getRGB(x,y)>>>24)&0xff);
        return m;
    }

    // Reproduces fillRectangle (adjustfill=false => no normalization) then rasterizePgram.
    static byte[] mineFill(Rectangle2D r, AffineTransform txform) {
        if (txform == null) txform = new AffineTransform();
        double rx=r.getX(), ry=r.getY(), rw=r.getWidth(), rh=r.getHeight();
        double dx1=txform.getScaleX(), dy1=txform.getShearY();
        double dx2=txform.getShearX(), dy2=txform.getScaleY();
        double px = rx*dx1 + ry*dx2 + txform.getTranslateX();
        double py = rx*dy1 + ry*dy2 + txform.getTranslateY();
        dx1*=rw; dy1*=rw; dx2*=rh; dy2*=rh;
        byte[] mask = new byte[W*H];
        PgramAA.fillPgram(px,py,dx1,dy1,dx2,dy2,mask,W,H,null);
        return mask;
    }
    // Reproduces drawRectangle (STROKE_NORMALIZE) then rasterizePgram (inner+outer).
    static byte[] mineDraw(Rectangle2D r, AffineTransform txform, double lw) {
        if (txform == null) txform = new AffineTransform();
        double rx=r.getX(), ry=r.getY(), rw=r.getWidth(), rh=r.getHeight();
        double dx1=txform.getScaleX(), dy1=txform.getShearY();
        double dx2=txform.getShearX(), dy2=txform.getScaleY();
        double px = rx*dx1 + ry*dx2 + txform.getTranslateX();
        double py = rx*dy1 + ry*dy2 + txform.getTranslateY();
        double lw1 = len(dx1,dy1)*lw, lw2 = len(dx2,dy2)*lw;
        dx1*=rw; dy1*=rw; dx2*=rh; dy2*=rh;
        // STROKE_NORMALIZE (strokeHint != PURE)
        double newx=normalize(px), newy=normalize(py);
        dx1 = normalize(px+dx1)-newx; dy1 = normalize(py+dy1)-newy;
        dx2 = normalize(px+dx2)-newx; dy2 = normalize(py+dy2)-newy;
        px=newx; py=newy;
        lw1=Math.max(lw1,minPenSize); lw2=Math.max(lw2,minPenSize);
        double len1=len(dx1,dy1), len2=len(dx2,dy2);
        byte[] mask = new byte[W*H];
        if (lw1>=len1 || lw2>=len2) {
            // fillOuterParallelogram
            double udx1=dx1/len1, udy1=dy1/len1, udx2=dx2/len2, udy2=dy2/len2;
            if (len1==0){ if(len2==0){udx2=0;udy2=1;} udx1=udy2; udy1=-udx2; }
            else if (len2==0){ udx2=udy1; udy2=-udx1; }
            udx1*=lw1; udy1*=lw1; udx2*=lw2; udy2*=lw2;
            px-=(udx1+udx2)/2; py-=(udy1+udy2)/2;
            dx1+=udx1; dy1+=udy1; dx2+=udx2; dy2+=udy2;
            PgramAA.fillPgram(px,py,dx1,dy1,dx2,dy2,mask,W,H,null);
        } else {
            PgramAA.drawPgram(px,py,dx1,dy1,dx2,dy2,lw1/len1,lw2/len2,mask,W,H,null);
        }
        return mask;
    }

    static int diff(String name, byte[] a, byte[] b) {
        int n=0,mx=0;
        for (int i=0;i<a.length;i++){int d=Math.abs((a[i]&0xff)-(b[i]&0xff)); if(d!=0)n++; if(d>mx)mx=d;}
        System.out.printf("%-40s diffPixels=%d maxDelta=%d%n", name, n, mx);
        return n;
    }

    public static void main(String[] args) {
        int t=0;
        AffineTransform id = null;
        AffineTransform s15 = AffineTransform.getScaleInstance(1.5,1.5);
        // FILLS: fractional rects, identity & scaled
        Rectangle2D[] rects = {
            new Rectangle2D.Double(10.3,12.7,30,20),
            new Rectangle2D.Double(17.0,14.5,42.5,28.5),
            new Rectangle2D.Double(8.5,8.5,50.0,30.0),
            new Rectangle2D.Double(20.25,30.75,15.5,40.5),
            // Right edges at and past the clip's (x = W): JDK 25's MaskFill.c
            // INSERT_ACCUM skips a slice whose midpoint is CX2, which used to
            // write past the accumulator; no covered pixel changes.
            new Rectangle2D.Double(100.5,20.25,27.5,30.5),
            new Rectangle2D.Double(96.0,40.0,32.0,20.0),
            new Rectangle2D.Double(110.25,60.5,40.0,12.75),
        };
        for (Rectangle2D r : rects) {
            t += diff("fill "+r.getX()+" id", realFill(r,id), mineFill(r,id));
            t += diff("fill "+r.getX()+" s1.5", realFill(r,s15), mineFill(r,s15));
        }
        // DRAWS: box border (lw=1, JOIN_MITER default), identity & scaled
        BasicStroke b1 = new BasicStroke(1f);
        for (Rectangle2D r : rects) {
            t += diff("draw "+r.getX()+" lw1 id", realDraw(r,id,b1), mineDraw(r,id,1.0));
            t += diff("draw "+r.getX()+" lw1 s1.5", realDraw(r,s15,b1), mineDraw(r,s15,1.0));
        }
        BasicStroke b2 = new BasicStroke(2f);
        t += diff("draw lw2 id", realDraw(rects[2],id,b2), mineDraw(rects[2],id,2.0));

        System.out.println(t==0
            ? "RESULT: 0 alpha-mask diffs vs JDK fast-path, BYTE-IDENTICAL"
            : "RESULT: "+t+" total diff pixels");
        if (t!=0) System.exit(1);
    }
}
