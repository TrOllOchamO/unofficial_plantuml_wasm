// PROVENANCE: home-grown shim for java.awt.GradientPaint. Category: GLUE.
// Pulled by the PNG raster pipeline (DriverRectangleG2d/DriverPolygonG2d paint
// a box's gradient background via setPaint(new GradientPaint(...))). Carries
// the fields RasterGraphics2D needs to reproduce java.awt.GradientPaint's
// acyclic linear gradient. Kept off the SVG path.
package org.plantumlwasm.shim.java_awt;

// implements java.awt.Paint (like the REAL java.awt.GradientPaint): otherwise
// the shim's vtable is shorter than the one expected by a call site compiled
// against the real JDK -> the virtual dispatch (getPoint1/getColor1...) loads
// an out-of-bounds slot = wasm trap "out of bounds table access" (diagnosed
// via wasmdbg + disassembly: i32.load offset=128 on a too-short vtable). The
// Paint methods (createContext + getTransparency via Transparency) align the
// layout. createContext is never called (pixels rendered by hand).
public class GradientPaint implements java.awt.Paint {
    private final float x1, y1, x2, y2;
    private final java.awt.Color color1, color2;
    private final boolean cyclic;

    public GradientPaint(float x1, float y1, java.awt.Color color1,
                         float x2, float y2, java.awt.Color color2) {
        this(x1, y1, color1, x2, y2, color2, false);
    }

    public GradientPaint(float x1, float y1, java.awt.Color color1,
                         float x2, float y2, java.awt.Color color2, boolean cyclic) {
        this.x1 = x1; this.y1 = y1; this.color1 = color1;
        this.x2 = x2; this.y2 = y2; this.color2 = color2;
        this.cyclic = cyclic;
    }

    // API aligned on java.awt.GradientPaint (RasterGraphics2D, compiled
    // against the real JDK, calls getPoint1/getPoint2/getColor1/getColor2 -
    // present both here AND in the JDK => valid at javac and at the remapped
    // link).
    public org.plantumlwasm.shim.java_awt_geom.Point2D getPoint1() {
        return new org.plantumlwasm.shim.java_awt_geom.Point2D.Float(x1, y1);
    }
    public org.plantumlwasm.shim.java_awt_geom.Point2D getPoint2() {
        return new org.plantumlwasm.shim.java_awt_geom.Point2D.Float(x2, y2);
    }
    public java.awt.Color getColor1() { return color1; }
    public java.awt.Color getColor2() { return color2; }
    public boolean isCyclic() { return cyclic; }

    public int getTransparency() {
        int a1 = color1.getAlpha(), a2 = color2.getAlpha();
        return (a1 == 0xff && a2 == 0xff) ? 1 /*OPAQUE*/ : 3 /*TRANSLUCENT*/;
    }

    // Required by java.awt.Paint (vtable alignment). Never called: the
    // raster path computes pixels by hand in RasterGraphics2D.
    public java.awt.PaintContext createContext(java.awt.image.ColorModel cm,
            java.awt.Rectangle deviceBounds, java.awt.geom.Rectangle2D userBounds,
            java.awt.geom.AffineTransform xform, java.awt.RenderingHints hints) {
        return null;
    }
}
