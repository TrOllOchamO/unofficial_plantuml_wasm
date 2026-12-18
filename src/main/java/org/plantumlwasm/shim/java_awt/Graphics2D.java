// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.Graphics2D. Extends our Graphics stub so
 * FontMetrics.myFRC(Graphics) can `instanceof Graphics2D` without the
 * usual Graphics2D → Graphics linkage from the JDK module graph.
 *
 * None of these methods fire on our text-measurement path (we bypass
 * Graphics entirely and call Font.getStringBounds directly via
 * StringBounderTeaVM). Present only so other shim classes (FileFormat.gg
 * if ever resurrected) link cleanly.
 */
package org.plantumlwasm.shim.java_awt;

import org.plantumlwasm.shim.java_awt.font.FontRenderContext;

public abstract class Graphics2D extends Graphics {
    protected Graphics2D() {}
    public FontRenderContext getFontRenderContext() {
        return new FontRenderContext(null, false, false);
    }
    public void setFont(Font f) {}
    public void drawString(String s, int x, int y) {}
    public void drawString(String s, float x, float y) {}

    // PATCH (2026-05-11) : surface used by Batik svggen + JLM TeXIcon.
    // Bodies are stubs ; the actual SVGGraphics2D from Batik (linked via
    // teavm.properties remap of org.plantumlwasm.shim.org_apache_batik) overrides
    // these. Without them the abstract base would fail to link under the
    // svggen reachable set.
    public void setColor(java.awt.Color c) {}
    public java.awt.Color getColor() { return java.awt.Color.BLACK; }
    public RenderingHints getRenderingHints() { return new RenderingHints(); }
    public void setRenderingHints(java.util.Map<?, ?> hints) {}
    public void setTransform(org.plantumlwasm.shim.java_awt_geom.AffineTransform tx) {}
    // PATCH (2026-05-11) : surface used by Batik AbstractGraphics2D /
    // SVGGraphics2D when JLM's TeXIcon.paintIcon drives drawing.
    // Bodies are stubs ; Batik's SVGGraphics2D overrides them.
    public void fill(Shape s) {}
    public void draw(Shape s) {}
    public void fillRect(int x, int y, int width, int height) {}
    public void translate(double tx, double ty) {}
    public void scale(double sx, double sy) {}
    public void rotate(double theta) {}
    public void rotate(double theta, double x, double y) {}
    /** SHADOW DELTA (2026-05-12) : JLM's CharBox.draw paints math glyphs
     *  via g2.drawChars(arr, 0, 1, x, y), expecting JDK's default Graphics
     *  behaviour of delegating to drawString. Without this delegation
     *  Batik svggen's textAsShapes path never fires and math diagrams
     *  emit empty `<g/>` for every CharBox. Subclass (SVGGraphics2D)
     *  routes the drawString call through createGlyphVector + drawGlyphVector. */
    public void drawChars(char[] data, int offset, int length, int x, int y) {
        if (data == null || length <= 0) return;
        drawString(new String(data, offset, length), x, y);
    }
    public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {}
    public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {}
    public org.plantumlwasm.shim.java_awt_geom.AffineTransform getTransform() {
        return new org.plantumlwasm.shim.java_awt_geom.AffineTransform();
    }
    public void setStroke(java.awt.Stroke s) {}
    public java.awt.Stroke getStroke() { return null; }
    public void setRenderingHint(RenderingHints.Key key, Object value) {}
    public Object getRenderingHint(RenderingHints.Key key) { return null; }
    public void dispose() {}

    // PATCH (2026-06-19, feat/format-png-raster2): surface pulled by the PNG
    // raster pipeline (Driver*G2d / DriverShadowedG2d). Link-only
    // declarations; RasterGraphics2D (the PNG path's concrete Graphics2D)
    // overrides them. Never pulled while feature.format.png=false
    // (PatchFormatKeep removes the createUGraphicPNG branch -> these calls
    // become unreferenced).
    public void setPaint(java.awt.Paint paint) {}
    public java.awt.Paint getPaint() { return null; }
    public void setBackground(java.awt.Color color) {}
    public java.awt.Color getBackground() { return null; }
    public void setClip(Shape clip) {}
    public void setClip(int x, int y, int width, int height) {}
    public Shape getClip() { return null; }
    public Rectangle getClipBounds() { return null; }
    public void clipRect(int x, int y, int width, int height) {}
    public void clip(Shape s) {}
    public void drawLine(int x1, int y1, int x2, int y2) {}
    public FontMetrics getFontMetrics(Font f) { return null; }
    public boolean drawImage(java.awt.Image img, int x, int y,
            java.awt.image.ImageObserver o) { return true; }
    public void setComposite(java.awt.Composite comp) {}
    public java.awt.Composite getComposite() { return null; }

    /** Resizing variant, referenced by ditaa BitmapRenderer
     *  (renderCustomShape image) - a DEAD path through PlantUML: custom
     *  shapes require a -C config file that PSystemDitaa does not expose,
     *  and ImageHandler.loadImage (the jar's version) returns null. Loud
     *  failure rather than silently divergent rendering. */
    public boolean drawImage(java.awt.Image img, int x, int y, int width, int height,
            java.awt.image.ImageObserver o) {
        throw new UnsupportedOperationException("drawImage scaled");
    }
}
