// PROVENANCE: home-grown debug tool (wasm-vs-JVM differential harness). Category: GLUE (debug).
//
// PROBE registry: each probe runs a piece of code (typically an upstream
// port: Marlin, etc.) and returns a DETERMINISTIC string = a readable
// summary (`#...` line) + the REAL full-precision values, re-injectable
// (parse() reads back exactly what dump() wrote). The SAME code is compiled
// INTO the wasm (via WasmEntry, source `PROBE:name\n<input>`) AND run on the
// JVM (main here): tests/WasmDiff.java confronts the two outputs. The first
// differing line localizes the TOOLCHAIN divergence (provenance guarantees
// the SOURCE is identical to upstream; this harness covers the compiled
// BEHAVIOR).
//
// Chaining: one probe's output (a path) is the next one's input, to replay
// a call sequence (e.g. Dasher -> Stroker) and isolate the faulty step.
package org.plantumlwasm.probe;

import java.awt.BasicStroke;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;

import org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke;

public final class Probes {
    private Probes() {}

    /** Single entry point. `name` = probe name, `input` = serialized input (path) or "". */
    public static String run(String name, String input) {
        try {
            switch (name) {
                case "flatCubic":    return dump(flatCubic());
                case "strokeDash":   return dump(stroke(pathOrDefault(input), new float[] {3f, 3f}));
                case "strokeSolid":  return dump(stroke(pathOrDefault(input), null));
                case "dashOnly":     return dump(MarlinStroke.dashOnly(pathOrDefault(input), new float[] {3f, 3f}, 0f));
                case "collinear":    return collinear(firstCubic(pathOrDefault(input)));
                case "mathfns":      return mathfns();
                case "inflate":      return inflate();
                case "ditaafont":    return ditaafont();
                case "ditaafont2":   return ditaafont2();
                case "ditaasep":     return ditaasep();
                case "p2deq":        return p2deq();
                case "shadowoff":    return shadowoff();
                case "shadowoff2":   return shadowoff2();
                case "arcto":        return arcto();
                case "shadowrepro":  return shadowrepro();
                case "shadowrepro2": return shadowrepro2();
                case "mathicon":     return mathicon(input);
                case "mathascii":    return mathascii(input);
                case "mathsteps":    return mathsteps();
                case "mathdim":      return mathdim(input);
                case "mathnote":     return mathnote();
                case "mathtikz":     return mathtikz(input);
                case "texmathrt":    return texmathrt(input);
                case "locales":      return LocaleProbe.run(input);
                default:             return "ERR unknown probe: " + name;
            }
        } catch (Throwable t) {
            return "EXCEPTION " + t.getClass().getName() + ": " + t.getMessage();
        }
    }

    // ---- probes ----------------------------------------------------------
    /** The faulty json connector: a line + a FLAT cubic bezier (all at y=99.5). */
    static Path2D.Double flatCubic() {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(341, 99.5);
        p.lineTo(354, 99.5);
        p.curveTo(371.35, 99.5, 391.29, 99.5, 404.56, 99.5);
        return p;
    }

    /** Extracts the 1st cubic (moveTo + curveTo) as pts[8] = x1,y1,x2,y2,x3,y3,x4,y4. */
    static double[] firstCubic(Shape s) {
        double[] co = new double[6], out = new double[8];
        double cx = 0, cy = 0;
        for (PathIterator pi = s.getPathIterator(null); !pi.isDone(); pi.next()) {
            int t = pi.currentSegment(co);
            if (t == PathIterator.SEG_MOVETO) { cx = co[0]; cy = co[1]; }
            else if (t == PathIterator.SEG_CUBICTO) {
                out[0] = cx; out[1] = cy;
                out[2] = co[0]; out[3] = co[1]; out[4] = co[2]; out[5] = co[3];
                out[6] = co[4]; out[7] = co[5];
                return out;
            }
        }
        throw new IllegalArgumentException("no cubic in the input");
    }

    /** Mirror of the intermediates of Stroker.computeOffsetCubic's collinearity test. */
    static String collinear(double[] p) {
        double x1 = p[0], y1 = p[1], x2 = p[2], y2 = p[3];
        double x3 = p[4], y3 = p[5], x4 = p[6], y4 = p[7];
        double dx1 = x2 - x1, dy1 = y2 - y1;
        double dx4 = x4 - x3, dy4 = y4 - y3;
        double dot = dx1 * dx4 + dy1 * dy4;
        double dotsq = dot * dot;
        double l1sq = dx1 * dx1 + dy1 * dy1;
        double l4sq = dx4 * dx4 + dy4 * dy4;
        double prod = l1sq * l4sq;
        double ulp = Math.ulp(dotsq);
        double d = prod - dotsq;                 // Helpers.within(dotsq,prod,err) = withinD(prod-dotsq,err)
        boolean within = (d <= 4.0d * ulp) && (d >= -(4.0d * ulp));
        StringBuilder b = new StringBuilder();
        b.append("# within=").append(within).append(" dotsq-prod=").append(dotsq - prod)
         .append(" 4ulp=").append(4.0d * ulp).append('\n');
        b.append("dx1 ").append(dx1).append('\n');
        b.append("dx4 ").append(dx4).append('\n');
        b.append("dy1 ").append(dy1).append('\n');
        b.append("dy4 ").append(dy4).append('\n');
        b.append("dot ").append(dot).append('\n');
        b.append("dotsq ").append(dotsq).append('\n');
        b.append("l1sq ").append(l1sq).append('\n');
        b.append("l4sq ").append(l4sq).append('\n');
        b.append("prod ").append(prod).append('\n');
        b.append("ulp ").append(ulp).append('\n');
        b.append("within ").append(within).append('\n');
        return b.toString();
    }

    /** BROAD audit of java.lang.Math: each function over a sample, for
     *  wasm-vs-JVM diffing (WasmDiff). The lines that DIVERGE are latent
     *  TeaVM bugs (like ulp/cbrt/acos). Stable order for the diff. */
    static String mathfns() {
        StringBuilder b = new StringBuilder();
        double[] pos = {2.0, 0.5, 3.7, 0.123456789, 27.0, 1e-6, 100.0, 12.34, 1000000.0, 1e12, 3.14159};
        double[] any = {2.0, 0.5, -0.7, -3.7, 0.9994, 12.34, 0.0, 1.5, -1.5, 6.28, 1e-3};
        double[] m11 = {0.0, 0.3, -0.3, 0.5, -0.5, 0.9, -0.9, 0.99999, -0.99999, 0.7071067811865476};
        double[] rad = {0.0, 0.5, 1.0472, 2.0944, 1.2, 3.14159, -1.2, 0.785398, 6.0, 100.0};
        for (double v : pos) line(b, "sqrt", v, Math.sqrt(v));
        for (double v : pos) line(b, "cbrt", v, Math.cbrt(v));
        for (double v : pos) line(b, "exp", v, Math.exp(v));
        for (double v : pos) line(b, "log", v, Math.log(v));
        for (double v : pos) line(b, "log10", v, Math.log10(v));
        for (double v : pos) line(b, "log1p", v, Math.log1p(v));
        for (double v : pos) line(b, "expm1", v, Math.expm1(v));
        for (double v : pos) line(b, "pow_v_2.5", v, Math.pow(v, 2.5));
        for (double v : pos) line(b, "pow_2_v", v, Math.pow(2.0, v));
        for (double v : pos) line(b, "pow_v_1/3", v, Math.pow(v, 1.0 / 3.0));
        for (double v : rad) line(b, "sin", v, Math.sin(v));
        for (double v : rad) line(b, "cos", v, Math.cos(v));
        for (double v : rad) line(b, "tan", v, Math.tan(v));
        for (double v : m11) line(b, "asin", v, Math.asin(v));
        for (double v : m11) line(b, "acos", v, Math.acos(v));
        for (double v : any) line(b, "atan", v, Math.atan(v));
        for (double v : any) line(b, "atan2_v_2", v, Math.atan2(v, 2.0));
        for (double v : any) line(b, "sinh", v, Math.sinh(v));
        for (double v : any) line(b, "cosh", v, Math.cosh(v));
        for (double v : any) line(b, "tanh", v, Math.tanh(v));
        for (double v : any) line(b, "hypot_v_3", v, Math.hypot(v, 3.0));
        for (double v : any) line(b, "IEEErem_v_2.3", v, Math.IEEEremainder(v, 2.3));
        for (double v : any) line(b, "rint", v, Math.rint(v));
        for (double v : any) line(b, "ceil", v, Math.ceil(v));
        for (double v : any) line(b, "floor", v, Math.floor(v));
        for (double v : any) line(b, "round", v, (double) Math.round(v));
        for (double v : any) line(b, "ulp", v, Math.ulp(v));
        for (double v : any) line(b, "signum", v, Math.signum(v));
        for (double v : any) line(b, "nextUp", v, Math.nextUp(v));
        for (double v : any) line(b, "getExp", v, (double) Math.getExponent(v));
        for (double v : rad) line(b, "toRadians", v, Math.toRadians(v));
        for (double v : rad) line(b, "toDegrees", v, Math.toDegrees(v));
        return b.toString();
    }

    static void line(StringBuilder b, String fn, double in, double out) {
        b.append(fn).append(' ').append(in).append(" -> ").append(out).append('\n');
    }

    /** FontMeasurer metrics of the ditaa engine (text path: chosen size
     *  by getFontFor, ascent FontDesignMetrics, zHeight via GlyphVector
     *  .getOutline().getBounds(), widths getStringBounds). JVM side:
     *  run with pinned -Dsun.awt.fontconfig + FONTCONFIG_FILE (the CLI's
     *  font universe, "Dialog" -> DejaVu) otherwise host fonts diverge. */
    static String ditaafont() {
        StringBuilder sb = new StringBuilder();
        org.stathissideris.ascii2image.graphics.FontMeasurer fm =
                org.stathissideris.ascii2image.graphics.FontMeasurer.instance();
        for (int h = 6; h <= 22; h++) {
            java.awt.Font f = fm.getFontFor(h);
            sb.append("h=").append(h)
              .append(" size=").append(f.getSize2D())
              .append(" ascent=").append(fm.getAscent(f))
              .append(" z=").append(fm.getZHeight(f))
              .append(" wUser=").append(fm.getWidthFor("User", f))
              .append(" wditaa=").append(fm.getWidthFor("ditaa", f))
              .append(" hUser=").append(fm.getHeightFor("User", f))
              .append('\n');
        }
        return sb.toString();
    }

    /** Fine sweep of metrics at FRACTIONAL sizes (deriveFont x.5,
     *  a space only ditaa's FontMeasurer exercises). */
    static String ditaafont2() {
        StringBuilder sb = new StringBuilder();
        org.stathissideris.ascii2image.graphics.FontMeasurer fm =
                org.stathissideris.ascii2image.graphics.FontMeasurer.instance();
        java.awt.Font base = new java.awt.Font("Dialog", java.awt.Font.BOLD, 12);
        for (int half = 10; half <= 48; half++) {
            float size = half / 2f;
            java.awt.Font f = base.deriveFont(size);
            sb.append("size=").append(size)
              .append(" ascent=").append(fm.getAscent(f))
              .append(" wUser=").append(fm.getWidthFor("User", f))
              .append(" wi=").append(fm.getWidthFor("i", f))
              .append(" wW=").append(fm.getWidthFor("W", f))
              .append('\n');
        }
        return sb.toString();
    }

    /** ditaa geometric pipeline of case 008 (-S -r, stuck grid) down to the
     *  FINAL shapes (after separateCommonEdges + round corners): dump of each
     *  shape's points, list order. Localizes the separation divergence
     *  (edges moved too much/too little). */
    static String ditaasep() throws Exception {
        java.util.ArrayList<StringBuilder> rows = new java.util.ArrayList<>();
        for (String l : new String[]{
                "/--------+--------\\",
                "| left   | right  |",
                "+--------+--------+",
                "| lower  | corner |",
                "\\--------+--------/"}) rows.add(new StringBuilder(l));
        org.stathissideris.ascii2image.core.ConversionOptions opts =
                new org.stathissideris.ascii2image.core.ConversionOptions();
        opts.setDropShadows(false);
        opts.processingOptions.setAllCornersAreRound(true);
        opts.processingOptions.setPerformSeparationOfCommonEdges(true);
        org.stathissideris.ascii2image.text.TextGrid grid =
                new org.stathissideris.ascii2image.text.TextGrid();
        grid.initialiseWithLines(rows, opts.processingOptions);
        org.stathissideris.ascii2image.graphics.Diagram d =
                new org.stathissideris.ascii2image.graphics.Diagram(grid, opts);
        StringBuilder sb = new StringBuilder();
        sb.append("shapes=").append(d.getAllDiagramShapes().size()).append('\n');
        int i = 0;
        for (Object o : d.getAllDiagramShapes()) {
            org.stathissideris.ascii2image.graphics.DiagramShape s =
                    (org.stathissideris.ascii2image.graphics.DiagramShape) o;
            sb.append('#').append(i++).append(" type=").append(s.getType()).append(" pts=");
            for (Object p : s.getPoints()) {
                org.stathissideris.ascii2image.graphics.ShapePoint sp =
                        (org.stathissideris.ascii2image.graphics.ShapePoint) p;
                sb.append('(').append(sp.x).append(',').append(sp.y).append(',')
                  .append(sp.getType()).append(')');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** instanceof internal to the geom PORTS (Point2D.equals does
     *  `obj instanceof Point2D`: a shim FQN constant left unmapped?). */
    static String p2deq() {
        java.awt.geom.Point2D a = new java.awt.geom.Point2D.Float(1f, 2f);
        java.awt.geom.Point2D b = new java.awt.geom.Point2D.Float(1f, 2f);
        org.stathissideris.ascii2image.graphics.ShapePoint p =
                new org.stathissideris.ascii2image.graphics.ShapePoint(3f, 4f);
        org.stathissideris.ascii2image.graphics.ShapePoint q =
                new org.stathissideris.ascii2image.graphics.ShapePoint(3f, 4f);
        return "p2d.equals=" + a.equals(b) + " shapePoint.equals=" + p.equals(q)
                + " instanceofP2D=" + (((Object) a) instanceof java.awt.geom.Point2D);
    }

    /** Replays DriverShadowedG2d.drawShadow's offscreen scenario (fill of a
     *  (170,170,170)-colored rect on transparent ARGB, then ConvolveOp
     *  6x6 EDGE_NO_OP dst=null) and dumps the pixels AFTER FILL then AFTER
     *  BLUR. JVM = real java.awt; wasm = our shims. First diverging line =
     *  the faulty link. */
    static String shadowoff() {
        final double deltaShadow = 4, dpiFactor = 1;
        // FRACTIONAL rect: exercises AA (partial coverages) on the
        // transparent ARGB background, like the real participant boxes.
        final java.awt.geom.Rectangle2D bounds =
                new java.awt.geom.Rectangle2D.Double(0.3, 0.7, 20.4, 10.6);
        final double w = (bounds.getWidth() + deltaShadow * 2 + 6) * dpiFactor;
        final double h = (bounds.getHeight() + deltaShadow * 2 + 6) * dpiFactor;
        java.awt.image.BufferedImage destination =
                new java.awt.image.BufferedImage((int) w, (int) h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.scale(dpiFactor, dpiFactor);
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.setColor(new java.awt.Color(170, 170, 170));
        gg.fill(bounds);
        gg.dispose();
        StringBuilder sb = new StringBuilder();
        dumpArgb(sb, "FILL", destination);
        final int blurRadius = 6;
        final float[] elements = new float[(int) (blurRadius * blurRadius * dpiFactor)];
        for (int k = 0; k < elements.length; k++) elements[k] = (float) (1.0 / elements.length);
        final java.awt.image.Kernel myKernel = new java.awt.image.Kernel(
                (int) (blurRadius * Math.sqrt(dpiFactor)), (int) (blurRadius * Math.sqrt(dpiFactor)), elements);
        final java.awt.image.ConvolveOp simpleBlur =
                new java.awt.image.ConvolveOp(myKernel, java.awt.image.ConvolveOp.EDGE_NO_OP, null);
        destination = simpleBlur.filter(destination, null);
        dumpArgb(sb, "BLUR", destination);
        // BLIT step: the blurred offscreen drawn on a white RGB canvas,
        // like drawShadow -> g2d.drawImage(destination, x, y, null).
        final java.awt.image.BufferedImage canvas = new java.awt.image.BufferedImage(
                destination.getWidth() + 8, destination.getHeight() + 8,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.awt.Graphics2D cg = canvas.createGraphics();
        cg.setColor(java.awt.Color.WHITE);
        cg.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        cg.drawImage(destination, 3, 3, null);
        cg.dispose();
        dumpArgb(sb, "BLIT", canvas);
        return sb.toString();
    }

    /** Variant with CURVED shapes + draw(Line2D): the whole drawShadow /
     *  drawOnlyLineShadow scenario per shape (fill or draw offscreen ARGB,
     *  blur, blit), like the svek shadows (usecase/state/component). */
    static String shadowoff2() {
        StringBuilder sb = new StringBuilder();
        oneShadow(sb, "ELL", new java.awt.geom.Ellipse2D.Double(0.37, 0.81, 33.4, 21.7), false);
        oneShadow(sb, "RR", new java.awt.geom.RoundRectangle2D.Double(0.37, 0.81, 33.4, 21.7, 12.0, 12.0), false);
        java.awt.geom.Path2D.Double poly = new java.awt.geom.Path2D.Double();
        poly.moveTo(0.37, 0.81); poly.lineTo(30.2, 4.6); poly.lineTo(21.9, 21.7); poly.closePath();
        oneShadow(sb, "POLY", poly, false);
        oneShadow(sb, "LINE", new java.awt.geom.Line2D.Double(0.37, 0.81, 30.2, 21.7), true);
        // Typical dot spline (link shadow in a state cluster): a cubic
        // at fractional coordinates, drawOnlyLineShadow path (DRAW).
        java.awt.geom.Path2D.Double spline = new java.awt.geom.Path2D.Double();
        spline.moveTo(11.6459, 0.2521);
        spline.curveTo(11.6459, 4.4067, 11.6459, 10.5391, 11.6459, 15.3763);
        oneShadow(sb, "SPLINE", spline, true);
        java.awt.geom.Path2D.Double spline2 = new java.awt.geom.Path2D.Double();
        spline2.moveTo(0.3701, 0.8123);
        spline2.curveTo(5.21, 7.9, 18.4, 12.3, 27.83, 19.42);
        oneShadow(sb, "SPLINE2", spline2, true);
        // Whole Special scenario (clip Area full - shape at the blit).
        java.awt.geom.Path2D.Double spline3 = new java.awt.geom.Path2D.Double();
        spline3.moveTo(11.6459, 0.2521);
        spline3.curveTo(11.6459, 4.4067, 11.6459, 10.5391, 11.6459, 15.3763);
        oneShadowSpecial(sb, "SP3", spline3);
        java.awt.geom.Path2D.Double spline4 = new java.awt.geom.Path2D.Double();
        spline4.moveTo(0.3701, 0.8123);
        spline4.curveTo(5.21, 7.9, 18.4, 12.3, 27.83, 19.42);
        oneShadowSpecial(sb, "SP4", spline4);
        // Shadow blit under a FRACTIONAL canvas TRANSLATE (the real state of
        // svek clusters, never probed: all probes were at identity).
        oneShadowTx(sb, "TXF", new java.awt.geom.RoundRectangle2D.Double(0.37, 0.81, 33.4, 21.7, 12, 12), 0.37, 8.13);
        oneShadowTx(sb, "TXI", new java.awt.geom.RoundRectangle2D.Double(0.37, 0.81, 33.4, 21.7, 12, 12), 3.0, 7.0);
        return sb.toString();
    }

    /** drawShadow with a TRANSLATE (tx, ty) set on the canvas at blit time,
     *  like the g2d state while rendering a svek cluster. */
    private static void oneShadowTx(StringBuilder sb, String tag, java.awt.Shape shape,
                                    double txx, double txy) {
        final double deltaShadow = 4;
        final java.awt.geom.Rectangle2D bounds = shape.getBounds2D();
        java.awt.image.BufferedImage destination = new java.awt.image.BufferedImage(
                (int) (bounds.getWidth() + deltaShadow * 2 + 6),
                (int) (bounds.getHeight() + deltaShadow * 2 + 6),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.setColor(new java.awt.Color(170, 170, 170));
        gg.fill(shape);
        gg.dispose();
        final float[] elements = new float[36];
        for (int k = 0; k < 36; k++) elements[k] = 1f / 36f;
        destination = new java.awt.image.ConvolveOp(new java.awt.image.Kernel(6, 6, elements),
                java.awt.image.ConvolveOp.EDGE_NO_OP, null).filter(destination, null);
        final java.awt.image.BufferedImage canvas = new java.awt.image.BufferedImage(
                destination.getWidth() + 14, destination.getHeight() + 14,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.awt.Graphics2D cg = canvas.createGraphics();
        cg.setColor(java.awt.Color.WHITE);
        cg.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        cg.translate(txx, txy);
        cg.drawImage(destination, (int) bounds.getMinX(), (int) bounds.getMinY(), null);
        cg.dispose();
        dumpArgb(sb, tag + "-BLIT", canvas);
    }

    /** EXACT REPLAY of the 3 shadows of the composite-state mini case
     *  (coordinates from the SHDRAW/SHFILL trace of the real wasm render):
     *  cluster outline as
     *  drawOnlyLineShadowSpecial (delta=3) + 2 fills (ellipse init, roundrect
     *  state), stacked on a white 121x181 canvas like the diagram. */
    static String shadowrepro() {
        final java.awt.image.BufferedImage canvas =
                new java.awt.image.BufferedImage(121, 181, java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.awt.Graphics2D g2d = canvas.createGraphics();
        g2d.setColor(java.awt.Color.WHITE);
        g2d.fillRect(0, 0, 121, 181);
        g2d.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                java.awt.RenderingHints.VALUE_ANTIALIAS_ON);

        // 1. Cluster: roundrect outline (kappa cubics), Special delta=3.
        java.awt.geom.Path2D.Double cl = new java.awt.geom.Path2D.Double();
        cl.moveTo(7.0, 19.5);
        cl.lineTo(7.0, 156.796875);
        cl.curveTo(7.0, 163.70043437288493, 12.596440627115083, 169.296875, 19.5, 169.296875);
        cl.lineTo(96.283203125, 169.296875);
        cl.curveTo(103.18676249788491, 169.296875, 108.783203125, 163.70043437288493, 108.783203125, 156.796875);
        cl.lineTo(108.783203125, 19.5);
        cl.curveTo(108.783203125, 12.596440627115083, 103.18676249788491, 7.0, 96.283203125, 7.0);
        cl.lineTo(19.5, 7.0);
        cl.curveTo(12.596440627115083, 7.0, 7.0, 12.596440627115083, 7.0, 19.5);
        cl.closePath();
        reproSpecial(g2d, cl, 3.0);

        // 2. Init circle (ellipse 20x20), fill delta=3.
        reproFill(g2d, new java.awt.geom.Ellipse2D.Double(39.39, 44.296875, 20.0, 20.0), 3.0);

        // 3. State Step1 (roundrect as cubics), fill delta=3.
        java.awt.geom.Path2D.Double st = new java.awt.geom.Path2D.Double();
        st.moveTo(19.0, 112.796875);
        st.lineTo(19.0, 137.796875);
        st.curveTo(19.0, 144.70043437288493, 24.596440627115083, 150.296875, 31.5, 150.296875);
        st.lineTo(67.283203125, 150.296875);
        st.curveTo(74.18676249788491, 150.296875, 79.783203125, 144.70043437288493, 79.783203125, 137.796875);
        st.lineTo(79.783203125, 112.796875);
        st.curveTo(79.783203125, 105.89331562711509, 74.18676249788491, 100.296875, 67.283203125, 100.296875);
        st.lineTo(31.5, 100.296875);
        st.curveTo(24.596440627115083, 100.296875, 19.0, 105.89331562711509, 19.0, 112.796875);
        st.closePath();
        reproFill(g2d, st, 3.0);
        g2d.dispose();

        StringBuilder sb = new StringBuilder();
        dumpArgb(sb, "REPRO", canvas);
        return sb.toString();
    }

    /** Offscreen of the cluster outline ALONE, POST-DRAW dump (before
     *  blur): isolates the non-AA stroke pixels of the kappa-cubics path. */
    static String shadowrepro2() {
        java.awt.geom.Path2D.Double cl = new java.awt.geom.Path2D.Double();
        cl.moveTo(7.0, 19.5);
        cl.lineTo(7.0, 156.796875);
        cl.curveTo(7.0, 163.70043437288493, 12.596440627115083, 169.296875, 19.5, 169.296875);
        cl.lineTo(96.283203125, 169.296875);
        cl.curveTo(103.18676249788491, 169.296875, 108.783203125, 163.70043437288493, 108.783203125, 156.796875);
        cl.lineTo(108.783203125, 19.5);
        cl.curveTo(108.783203125, 12.596440627115083, 103.18676249788491, 7.0, 96.283203125, 7.0);
        cl.lineTo(19.5, 7.0);
        cl.curveTo(12.596440627115083, 7.0, 7.0, 12.596440627115083, 7.0, 19.5);
        cl.closePath();
        final double deltaShadow = 3.0;
        final java.awt.geom.Rectangle2D bounds = cl.getBounds2D();
        java.awt.image.BufferedImage destination = new java.awt.image.BufferedImage(
                (int) (bounds.getWidth() + deltaShadow * 2 + 6),
                (int) (bounds.getHeight() + deltaShadow * 2 + 6),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.draw(cl);
        gg.dispose();
        StringBuilder sb = new StringBuilder();
        dumpArgb(sb, "CLDRAW", destination);
        return sb.toString();
    }

    /** = DriverShadowedG2d.drawShadow (branche fill), dpiFactor 1. */
    private static void reproFill(java.awt.Graphics2D g2d, java.awt.Shape shape, double deltaShadow) {
        final java.awt.geom.Rectangle2D bounds = shape.getBounds2D();
        java.awt.image.BufferedImage destination = new java.awt.image.BufferedImage(
                (int) (bounds.getWidth() + deltaShadow * 2 + 6),
                (int) (bounds.getHeight() + deltaShadow * 2 + 6),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.scale(1, 1);
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.setColor(new java.awt.Color(170, 170, 170));
        gg.fill(shape);
        gg.dispose();
        destination = blur6(destination);
        final java.awt.geom.AffineTransform at = g2d.getTransform();
        g2d.scale(1, 1);
        g2d.drawImage(destination, (int) bounds.getMinX(), (int) bounds.getMinY(), null);
        g2d.setTransform(at);
    }

    /** = DriverShadowedG2d.drawOnlyLineShadowSpecial, dpiFactor 1. */
    private static void reproSpecial(java.awt.Graphics2D g2d, java.awt.Shape shape, double deltaShadow) {
        final java.awt.geom.Rectangle2D bounds = shape.getBounds2D();
        java.awt.image.BufferedImage destination = new java.awt.image.BufferedImage(
                (int) (bounds.getWidth() + deltaShadow * 2 + 6),
                (int) (bounds.getHeight() + deltaShadow * 2 + 6),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.scale(1, 1);
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.draw(shape);
        gg.dispose();
        destination = blur6(destination);
        final java.awt.geom.AffineTransform at = g2d.getTransform();
        g2d.scale(1, 1);
        final java.awt.Shape sav = g2d.getClip();
        final java.awt.geom.Area full = new java.awt.geom.Area(
                new java.awt.geom.Rectangle2D.Double(0, 0,
                        bounds.getMaxX() + deltaShadow * 2 + 6, bounds.getMaxY() + deltaShadow * 2 + 6));
        full.subtract(new java.awt.geom.Area(shape));
        g2d.setClip(full);
        g2d.drawImage(destination, (int) bounds.getMinX(), (int) bounds.getMinY(), null);
        g2d.setClip(sav);
        g2d.setTransform(at);
    }

    private static java.awt.image.BufferedImage blur6(java.awt.image.BufferedImage src) {
        final float[] elements = new float[36];
        for (int k = 0; k < 36; k++) elements[k] = 1f / 36f;
        return new java.awt.image.ConvolveOp(new java.awt.image.Kernel(6, 6, elements),
                java.awt.image.ConvolveOp.EDGE_NO_OP, null).filter(src, null);
    }

    /** FULL-PRECISION coordinates of the segments of an ExtendedGeneralPath
     *  with arcTo (the svek clusters' path: sin/cos/atan2 trigonometry,
     *  suspected of drifting by one ULP, wasm vs JVM intrinsics). */
    static String arcto() {
        StringBuilder sb = new StringBuilder();
        net.sourceforge.plantuml.klimt.drawing.g2d.ExtendedGeneralPath p =
                new net.sourceforge.plantuml.klimt.drawing.g2d.ExtendedGeneralPath();
        p.moveTo(10.5, 0.37);
        p.lineTo(80.21, 0.37);
        p.arcTo(10.0, 10.0, 0, false, true, 90.21, 10.37);
        p.lineTo(90.21, 40.83);
        p.arcTo(10.0, 10.0, 0, false, true, 80.21, 50.83);
        p.closePath();
        final double[] c = new double[6];
        for (java.awt.geom.PathIterator pi = p.getPathIterator(null); !pi.isDone(); pi.next()) {
            int t = pi.currentSegment(c);
            sb.append(t);
            int n = t == 0 || t == 1 ? 2 : (t == 2 ? 4 : (t == 3 ? 6 : 0));
            for (int i = 0; i < n; i++) sb.append(' ').append(c[i]);
            sb.append('\n');
        }
        return sb.toString();
    }

    /** The WHOLE drawOnlyLineShadowSpecial scenario: draw offscreen, blur,
     *  then blit under CLIP Area(full) - Area(shape) on a white canvas. */
    private static void oneShadowSpecial(StringBuilder sb, String tag, java.awt.Shape shape) {
        final double deltaShadow = 4, dpiFactor = 1;
        final java.awt.geom.Rectangle2D bounds = shape.getBounds2D();
        final double w = (bounds.getWidth() + deltaShadow * 2 + 6) * dpiFactor;
        final double h = (bounds.getHeight() + deltaShadow * 2 + 6) * dpiFactor;
        java.awt.image.BufferedImage destination =
                new java.awt.image.BufferedImage((int) w, (int) h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        gg.setColor(new java.awt.Color(30, 30, 30));
        gg.draw(shape);
        gg.dispose();
        final int blurRadius = 6;
        final float[] elements = new float[blurRadius * blurRadius];
        for (int k = 0; k < elements.length; k++) elements[k] = (float) (1.0 / elements.length);
        final java.awt.image.Kernel myKernel = new java.awt.image.Kernel(blurRadius, blurRadius, elements);
        final java.awt.image.ConvolveOp simpleBlur =
                new java.awt.image.ConvolveOp(myKernel, java.awt.image.ConvolveOp.EDGE_NO_OP, null);
        destination = simpleBlur.filter(destination, null);
        final java.awt.image.BufferedImage canvas = new java.awt.image.BufferedImage(
                (int) (bounds.getMaxX() + deltaShadow * 2 + 6) + 4,
                (int) (bounds.getMaxY() + deltaShadow * 2 + 6) + 4,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.awt.Graphics2D cg = canvas.createGraphics();
        cg.setColor(java.awt.Color.WHITE);
        cg.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        final java.awt.Shape sav = cg.getClip();
        final java.awt.geom.Area full = new java.awt.geom.Area(
                new java.awt.geom.Rectangle2D.Double(0, 0,
                        bounds.getMaxX() + deltaShadow * 2 + 6, bounds.getMaxY() + deltaShadow * 2 + 6));
        full.subtract(new java.awt.geom.Area(shape));
        cg.setClip(full);
        cg.drawImage(destination, (int) bounds.getMinX(), (int) bounds.getMinY(), null);
        cg.setClip(sav);
        cg.dispose();
        dumpArgb(sb, tag + "-SPECIAL", canvas);
    }

    private static void oneShadow(StringBuilder sb, String tag, java.awt.Shape shape, boolean isLine) {
        final double deltaShadow = 4, dpiFactor = 1;
        final java.awt.geom.Rectangle2D bounds = shape.getBounds2D();
        final double w = (bounds.getWidth() + deltaShadow * 2 + 6) * dpiFactor;
        final double h = (bounds.getHeight() + deltaShadow * 2 + 6) * dpiFactor;
        java.awt.image.BufferedImage destination =
                new java.awt.image.BufferedImage((int) w, (int) h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D gg = destination.createGraphics();
        gg.scale(dpiFactor, dpiFactor);
        gg.translate(deltaShadow - bounds.getMinX(), deltaShadow - bounds.getMinY());
        if (isLine) {
            gg.setColor(new java.awt.Color(30, 30, 30));
            gg.draw(shape);
        } else {
            gg.setColor(new java.awt.Color(170, 170, 170));
            gg.fill(shape);
        }
        gg.dispose();
        dumpArgb(sb, tag + "-FILL", destination);
        final int blurRadius = 6;
        final float[] elements = new float[(int) (blurRadius * blurRadius * dpiFactor)];
        for (int k = 0; k < elements.length; k++) elements[k] = (float) (1.0 / elements.length);
        final java.awt.image.Kernel myKernel = new java.awt.image.Kernel(
                (int) (blurRadius * Math.sqrt(dpiFactor)), (int) (blurRadius * Math.sqrt(dpiFactor)), elements);
        final java.awt.image.ConvolveOp simpleBlur =
                new java.awt.image.ConvolveOp(myKernel, java.awt.image.ConvolveOp.EDGE_NO_OP, null);
        destination = simpleBlur.filter(destination, null);
        dumpArgb(sb, tag + "-BLUR", destination);
    }

    private static void dumpArgb(StringBuilder sb, String tag, java.awt.image.BufferedImage img) {
        for (int y = 0; y < img.getHeight(); y++) {
            sb.append(tag).append(' ').append(y).append(':');
            for (int x = 0; x < img.getWidth(); x++)
                sb.append(' ').append(Integer.toHexString(img.getRGB(x, y)));
            sb.append('\n');
        }
    }

    /** Tests java.util.zip.Deflater/Inflater (used by PNGJ to decode the
     *  embedded {{salt}} sub-diagram's PNG). */
    static String inflate() {
        try {
            byte[] orig = new byte[512];
            for (int i = 0; i < orig.length; i++) orig[i] = (byte) ((i * 37 + 11) & 0xff);
            java.util.zip.Deflater def = new java.util.zip.Deflater();
            def.setInput(orig); def.finish();
            byte[] comp = new byte[1024];
            int clen = def.deflate(comp); def.end();
            java.util.zip.Inflater inf = new java.util.zip.Inflater();
            inf.setInput(comp, 0, clen);
            byte[] out = new byte[512];
            int olen = inf.inflate(out); inf.end();
            boolean ok = olen == orig.length;
            if (ok) for (int i = 0; i < olen; i++) if (out[i] != orig[i]) { ok = false; break; }
            return "deflate " + clen + "o -> inflate " + olen + "o, roundtrip=" + ok;
        } catch (Throwable t) {
            return "EXCEPTION " + t.getClass().getName() + ": " + t.getMessage();
        }
    }

    static Shape stroke(Shape s, float[] dash) {
        return MarlinStroke.stroke(s, null, 1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f);
    }

    static Path2D.Double pathOrDefault(String input) {
        return (input == null || input.trim().isEmpty()) ? flatCubic() : parse(input);
    }

    // ---- serialization (readable summary + full-precision values) --------
    static String dump(Shape c) {
        StringBuilder path = new StringBuilder();
        double[] co = new double[6];
        int nseg = 0;
        double minx = Double.POSITIVE_INFINITY, maxx = Double.NEGATIVE_INFINITY;
        double miny = Double.POSITIVE_INFINITY, maxy = Double.NEGATIVE_INFINITY;
        for (PathIterator pi = c.getPathIterator(null); !pi.isDone(); pi.next()) {
            int t = pi.currentSegment(co);
            char ch = t == 0 ? 'M' : t == 1 ? 'L' : t == 2 ? 'Q' : t == 3 ? 'C' : 'Z';
            path.append(ch);
            int np = (t == 0 || t == 1) ? 1 : t == 2 ? 2 : t == 3 ? 3 : 0;
            for (int k = 0; k < np; k++) {
                double x = co[2 * k], y = co[2 * k + 1];
                path.append(' ').append(x).append(' ').append(y);
                minx = Math.min(minx, x); maxx = Math.max(maxx, x);
                miny = Math.min(miny, y); maxy = Math.max(maxy, y);
            }
            path.append(";\n");
            nseg++;
        }
        return "# nseg=" + nseg + " x=[" + minx + "," + maxx + "] y=[" + miny + "," + maxy + "]\n" + path;
    }

    static Path2D.Double parse(String s) {
        Path2D.Double p = new Path2D.Double();
        for (String seg : s.split(";")) {
            seg = seg.trim();
            if (seg.isEmpty() || seg.charAt(0) == '#') continue;
            char ch = seg.charAt(0);
            String rest = seg.substring(1).trim();
            String[] tk = rest.isEmpty() ? new String[0] : rest.split("\\s+");
            double[] v = new double[tk.length];
            for (int i = 0; i < tk.length; i++) v[i] = Double.parseDouble(tk[i]);
            switch (ch) {
                case 'M': p.moveTo(v[0], v[1]); break;
                case 'L': p.lineTo(v[0], v[1]); break;
                case 'Q': p.quadTo(v[0], v[1], v[2], v[3]); break;
                case 'C': p.curveTo(v[0], v[1], v[2], v[3], v[4], v[5]); break;
                case 'Z': p.closePath(); break;
                default: break;
            }
        }
        return p;
    }

    /** Chaine jlatexmath complete (TeXFormula -> TeXIcon -> raster ARGB) :
     *  dims/baseline + pixel hash, or the COMPLETE exception (the CLI's text
     *  fallback is triggered by an exception; the probe shows it). */
    static String mathicon(String input) {
        StringBuilder sb = new StringBuilder();
        boolean grid = input != null && input.startsWith("grid:");
        if (grid) input = input.substring(5);
        String tex = (input == null || input.isEmpty())
                ? "\\sum_{i=0}^{n-1} (a_i + b_i^2) = \\int_0^\\infty e^{-x}\\,dx" : input;
        try {
            org.scilab.forge.jlatexmath.TeXFormula formula =
                    new org.scilab.forge.jlatexmath.TeXFormula(tex);
            org.scilab.forge.jlatexmath.TeXIcon icon = formula.new TeXIconBuilder()
                    .setStyle(org.scilab.forge.jlatexmath.TeXConstants.STYLE_DISPLAY)
                    .setSize(20f).build();
            icon.setInsets(new java.awt.Insets(1, 1, 1, 1));
            sb.append("w=").append(icon.getIconWidth())
              .append(" h=").append(icon.getIconHeight())
              .append(" d=").append(icon.getIconDepth())
              .append(" bl=").append(icon.getBaseLine()).append('\n');
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                    icon.getIconWidth(), icon.getIconHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = img.createGraphics();
            icon.setForeground(java.awt.Color.BLACK);
            icon.paintIcon(null, g2, 0, 0);
            long sum = 0;
            int nonzero = 0;
            for (int y = 0; y < img.getHeight(); y++)
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    sum = sum * 31 + rgb;
                    if ((rgb >>> 24) != 0) nonzero++;
                }
            sb.append("rasterhash=").append(sum).append(" nonzero=").append(nonzero).append('\n');
            if (grid) {
                for (int y = 0; y < img.getHeight(); y++) {
                    sb.append(String.format("%3d ", y));
                    for (int x = 0; x < img.getWidth(); x++)
                        sb.append(String.format("%02x", img.getRGB(x, y) >>> 24));
                    sb.append('\n');
                }
            }
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    /** asciimath -> TeX conversion (pure-Java ASCIIMathTeXImg), @startmath path. */
    static String mathascii(String input) {
        StringBuilder sb = new StringBuilder();
        String ascii = (input == null || input.isEmpty()) ? "int_0^1 f(x) dx" : input;
        try {
            String tex = new net.sourceforge.plantuml.math.ASCIIMathTeXImg().getTeX(ascii);
            sb.append("tex=").append(tex).append('\n');
            sb.append(mathicon(tex));
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    /** Bisection of the jlatexmath render chain into independent steps: the
     *  first step that differs (or breaks) localizes the faulty site without
     *  rebuild iterations. */
    static String mathsteps() {
        StringBuilder sb = new StringBuilder();
        step(sb, "ub-of-a", () -> String.valueOf(Character.UnicodeBlock.of('a')));
        step(sb, "ub-basiclatin", () -> String.valueOf(Character.UnicodeBlock.BASIC_LATIN));
        step(sb, "ub-eq", () -> String.valueOf(
                Character.UnicodeBlock.of('a').equals(Character.UnicodeBlock.BASIC_LATIN)));
        step(sb, "ub-mapkey", () -> {
            java.util.HashMap<Character.UnicodeBlock, String> m = new java.util.HashMap<>();
            m.put(Character.UnicodeBlock.of('a'), "latin");
            return m.containsKey(Character.UnicodeBlock.of('z')) + "/" + m.get(Character.UnicodeBlock.of('b'));
        });
        step(sb, "dtf-new", () -> {
            new org.scilab.forge.jlatexmath.DefaultTeXFont(20f);
            return "ok";
        });
        step(sb, "dtf-getchar", () -> {
            org.scilab.forge.jlatexmath.Char c = new org.scilab.forge.jlatexmath.DefaultTeXFont(20f)
                    .getChar('x', "mathnormal", org.scilab.forge.jlatexmath.TeXConstants.STYLE_DISPLAY);
            return c.getWidth() + "," + c.getHeight() + "," + c.getFontCode();
        });
        step(sb, "formula-x", () -> {
            new org.scilab.forge.jlatexmath.TeXFormula("x");
            return "ok";
        });
        step(sb, "icon-x", () -> {
            org.scilab.forge.jlatexmath.TeXFormula f = new org.scilab.forge.jlatexmath.TeXFormula("x");
            org.scilab.forge.jlatexmath.TeXIcon icon = f.new TeXIconBuilder()
                    .setStyle(org.scilab.forge.jlatexmath.TeXConstants.STYLE_DISPLAY).setSize(20f).build();
            return icon.getIconWidth() + "x" + icon.getIconHeight();
        });
        step(sb, "icon-digits", () -> {
            org.scilab.forge.jlatexmath.TeXFormula f = new org.scilab.forge.jlatexmath.TeXFormula("12+3");
            org.scilab.forge.jlatexmath.TeXIcon icon = f.new TeXIconBuilder()
                    .setStyle(org.scilab.forge.jlatexmath.TeXConstants.STYLE_DISPLAY).setSize(20f).build();
            return icon.getIconWidth() + "x" + icon.getIconHeight();
        });
        step(sb, "icon-sum", () -> {
            org.scilab.forge.jlatexmath.TeXFormula f =
                    new org.scilab.forge.jlatexmath.TeXFormula("\\sum_{i=0}^{n} i");
            org.scilab.forge.jlatexmath.TeXIcon icon = f.new TeXIconBuilder()
                    .setStyle(org.scilab.forge.jlatexmath.TeXConstants.STYLE_DISPLAY).setSize(20f).build();
            return icon.getIconWidth() + "x" + icon.getIconHeight();
        });
        return sb.toString();
    }

    /** Dimensions of ScientificEquationSafe.getImage (the MEASUREMENT path
     *  of AtomMath.calculateDimensionSlow), called twice: a gap between
     *  call0 and call1 signals a transient exception (text fallback served
     *  at measurement then real render at drawing, or the reverse). Input:
     *  "latex:<formula>" or "ascii:<formula>". */
    static String mathdim(String input) {
        StringBuilder sb = new StringBuilder();
        try {
            net.sourceforge.plantuml.math.ScientificEquationSafe eq =
                    input.startsWith("latex:")
                    ? net.sourceforge.plantuml.math.ScientificEquationSafe.fromLatex(input.substring(6))
                    : net.sourceforge.plantuml.math.ScientificEquationSafe.fromAsciiMath(input.substring(6));
            for (int i = 0; i < 2; i++) {
                net.sourceforge.plantuml.klimt.awt.PortableImage img =
                        eq.getImage(net.sourceforge.plantuml.klimt.awt.XColor.BLACK,
                                    net.sourceforge.plantuml.klimt.awt.XColor.WHITE)
                          .withScale(1).getImage();
                sb.append("call").append(i).append(": ")
                  .append(img.getWidth()).append('x').append(img.getHeight()).append('\n');
            }
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    /** Measures the TextBlock of a note line containing an inline <latex>,
     *  with the default PNG bounder (the SAME path as the node size passed
     *  to dot by svek): that is where mt-004's PNG canvas gained +124 px on
     *  the wasm side. */
    static String mathnote() {
        StringBuilder sb = new StringBuilder();
        try {
            net.sourceforge.plantuml.klimt.font.StringBounder bounder =
                    net.sourceforge.plantuml.FileFormat.PNG.getDefaultStringBounder();
            sb.append("bounder=").append(bounder.getClass().getSimpleName()).append('\n');
            net.sourceforge.plantuml.klimt.font.UFont font =
                    net.sourceforge.plantuml.klimt.font.UFontFactory.sansSerif(12);
            net.sourceforge.plantuml.klimt.font.FontConfiguration fc =
                    net.sourceforge.plantuml.klimt.font.FontConfiguration.blackBlueTrue(font);
            net.sourceforge.plantuml.klimt.creole.Display display =
                    net.sourceforge.plantuml.klimt.creole.Display.create(
                            "<latex>\\alpha\\beta\\Gamma\\Omega</latex>");
            net.sourceforge.plantuml.klimt.shape.TextBlock tb = display.create(fc,
                    net.sourceforge.plantuml.klimt.geom.HorizontalAlignment.LEFT,
                    new net.sourceforge.plantuml.klimt.sprite.SpriteContainerEmpty());
            net.sourceforge.plantuml.klimt.geom.XDimension2D dim = tb.calculateDimension(bounder);
            sb.append("dim=").append(dim.getWidth()).append('x').append(dim.getHeight()).append('\n');
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    /** The TIKZ branch of AtomMath.calculateDimensionSlow measures the
     *  formula's SOURCE via bounder.calculateDimension(null, source): this
     *  probe compares that measurement (default LATEX bounder) JVM vs wasm. */
    static String mathtikz(String input) {
        StringBuilder sb = new StringBuilder();
        String src = (input == null || input.isEmpty()) ? "x^2+y_1=z_3^2" : input;
        try {
            net.sourceforge.plantuml.klimt.font.StringBounder b =
                    net.sourceforge.plantuml.FileFormat.LATEX.getDefaultStringBounder();
            sb.append("bounder=").append(b.getClass().getSimpleName()).append('\n');
            sb.append("tikzprop=").append(b.matchesProperty("TIKZ")).append('\n');
            net.sourceforge.plantuml.klimt.geom.XDimension2D d =
                    b.calculateDimension(null, src);
            sb.append("dim=").append(d.getWidth()).append('x').append(d.getHeight()).append('\n');
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    private interface Step { String call() throws Throwable; }

    private static void step(StringBuilder sb, String label, Step s) {
        sb.append(label).append(": ");
        try {
            sb.append(s.call());
        } catch (Throwable t) {
            sb.append("EX ").append(t.getClass().getName()).append(": ").append(t.getMessage());
            StackTraceElement[] st = t.getStackTrace();
            for (int i = 0; i < Math.min(10, st.length); i++) sb.append(" | ").append(st[i]);
        }
        sb.append('\n');
    }

    /** Runtime state of the texmath engine on the WASM SIDE: measures via
     *  TikzMetrics (font=null) and, on fallback, the parser's exact
     *  exception. */
    static String texmathrt(String input) {
        StringBuilder sb = new StringBuilder();
        String f = (input == null || input.isEmpty())
                ? "{\\int_{{0}}^{{1}}}{f{{\\left({x}\\right)}}}{\\left.{d}{x}\\right.}" : input;
        try {
            net.sourceforge.plantuml.klimt.geom.XDimension2D d =
                    org.plantumlwasm.runtime.TikzMetrics.dim(null, f);
            sb.append("dim=").append(d.getWidth()).append('x').append(d.getHeight()).append('\n');
        } catch (Throwable t) {
            dumpThrowable(sb, t);
        }
        return sb.toString();
    }

    private static void dumpThrowable(StringBuilder sb, Throwable t) {
        for (Throwable e = t; e != null; e = e.getCause()) {
            sb.append(e == t ? "EX " : "CAUSE ")
              .append(e.getClass().getName()).append(": ").append(e.getMessage()).append('\n');
            for (StackTraceElement s : e.getStackTrace())
                sb.append("  at ").append(s).append('\n');
        }
    }

    /** JVM side: `java ... Probes <name> [input]`. */
    public static void main(String[] args) {
        String name = args.length > 0 ? args[0] : "";
        String input = args.length > 1 ? args[1] : "";
        System.out.print(run(name, input));
    }
}
