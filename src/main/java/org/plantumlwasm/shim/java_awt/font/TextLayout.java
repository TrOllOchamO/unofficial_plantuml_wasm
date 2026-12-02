// PROVENANCE: v1 stub extended in v1.4 - getOutline() backed by FreeType
// (GlyphOutline), modeled on src/main/java/com/example/shim/java_awt/font/TextLayout.java.
// Metrics (advance/ascent/descent) unchanged (sfntly via FontMetricsEmbed). Category: GLUE.
/*
 * Shim of java.awt.font.TextLayout.
 *
 * Reached by DriverCenteredCharacterSvg (stereotype letters `<< (C,#...) >>`,
 * `(Z)`, `(A)`), which calls t.getOutline(null).getPathIterator(null) then
 * passes the iterator to svg.drawPathIterator to emit the letter as a
 * vector `<path>`.
 *
 * For a single-character input (the stereotype letter case) we route
 * through FreeType (GlyphOutline.buildPath) to get the glyph's real
 * outline - byte-identical to a real JVM's `Font.createGlyphVector` on the
 * same TTF (the JDK uses libfreetype FT_Load_Glyph). Multi-character
 * strings (DriverTextAsPathSvg, not registered on our path) keep an empty
 * path.
 *
 * The metrics (getAdvance/getAscent/getDescent) are still computed by
 * sfntly (FontMetricsEmbed) - no regression on text widths.
 */
package org.plantumlwasm.shim.java_awt.font;

import org.plantumlwasm.shim.font.FontMetricsEmbed;
import org.plantumlwasm.shim.font.GlyphOutline;
import org.plantumlwasm.shim.java_awt.Font;
import org.plantumlwasm.shim.java_awt.Rectangle;
import org.plantumlwasm.shim.java_awt.Shape;
import org.plantumlwasm.shim.java_awt_geom.AffineTransform;
import org.plantumlwasm.shim.java_awt_geom.PathIterator;
import org.plantumlwasm.shim.java_awt_geom.Point2D;
import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public final class TextLayout {

    private final String text;
    private final Font font;

    public TextLayout(String text, Font font, FontRenderContext frc) {
        this.text = text == null ? "" : text;
        this.font = font;
    }

    public Shape getOutline(AffineTransform tx) {
        if (font == null || text.isEmpty()) return EMPTY_SHAPE;
        // resolve() is user-aware: a family from render-puml's `fonts` arg
        // (or the logical-class fallback of a fonts.default=none build)
        // provides its OWN face - FreeType outlines loaded from its TTF
        // bytes. For a built-in face, strictly equivalent to the old
        // resolveVariant->buildPath(variant) (same slot, same cache key).
        final FontMetricsEmbed face =
                FontMetricsEmbed.resolve(font.getFamily(), font.getStyle());
        final int len = text.length();
        final GlyphOutline.Segment[] segs;
        final char[] tchars = text.toCharArray();
        if (org.plantumlwasm.shim.sun_font.FontUtilities.isComplexText(tchars, 0, tchars.length)) {
            // COMPLEX text (DriverTextAsPathG2d's dpi path, EPS-as-path...):
            // the real TextLayout outlines the SHAPED, bidi-ordered glyphs;
            // reuse the same layout chain (ComplexText: ported BidiBase +
            // ScriptRun + hb), positions in USER units (devScale 1: the
            // device transform flows through getPathIterator/g2d.fill).
            segs = GlyphOutline.buildComplexPath(face,
                    org.plantumlwasm.shim.font.ComplexText.layout(
                            face, text, (float) font.getSize2D(), 1f),
                    font.getSize2D());
        } else if (len == 1 || (len == 2 && Character.isHighSurrogate(text.charAt(0)))) {
            // Stereotype letter (`<< (C,#...) >>`, `(Z)`) - a single codepoint.
            segs = GlyphOutline.buildPath(text.codePointAt(0), face, font.getSize2D());
        } else {
            // Multi-glyph string (EPS text via DriverTextEps) - each glyph
            // translated by its accumulated advance (see
            // GlyphOutline.buildStringPath).
            segs = GlyphOutline.buildStringPath(text, face, font.getSize2D());
        }
        if (segs.length == 0) return EMPTY_SHAPE;
        // tx positions the outline (DriverTextAsPathG2d's baseline x,y
        // translation, or null for EPS/SVG). It is composed with the
        // transform requested by getPathIterator (g2d.fill's device
        // transform: the PNG scale goes through there). Without that
        // composition, text-as-path (the scale/rotation path) was rasterized
        // at the origin, at base size = missing text.
        return new GlyphShape(segs, tx);
    }

    private FontMetricsEmbed metrics() {
        return FontMetricsEmbed.forStyle(font == null ? 0 : font.getStyle());
    }

    /** jlatexmath JavaFontRenderingBox (fallback for characters outside the
     *  TeX fonts): metric bounds of the layout. JDK semantics: x=0,
     *  y=-ascent, w=advance, h=ascent+descent, from OUR metrics
     *  (FontMetricsEmbed). Byte-exactness to calibrate if a corpus case
     *  exercises this fallback. */
    public Rectangle2D getBounds() {
        if (font == null || text.isEmpty()) return new Rectangle2D.Float();
        final FontMetricsEmbed m = metrics();
        final double sz = font.getSize2D();
        final float asc = (float) m.ascent(sz);
        return new Rectangle2D.Float(0f, -asc,
                (float) m.width(text, sz), asc + (float) m.descent(sz));
    }

    /** jlatexmath JavaFontRenderingBox.draw: draws the layout at the (x, y)
     *  baseline - routed to g2.drawString (same FreeType glyph path as
     *  normal text). */
    public void draw(org.plantumlwasm.shim.java_awt.Graphics2D g2, float x, float y) {
        if (font == null || text.isEmpty()) return;
        final org.plantumlwasm.shim.java_awt.Font sav = g2.getFont();
        g2.setFont(font);
        g2.drawString(text, x, y);
        g2.setFont(sav);
    }

    public float getAdvance() {
        return font == null ? 0f : (float) metrics().width(text, font.getSize2D());
    }

    public float getAscent()  { return font == null ? 0f : (float) metrics().ascent(font.getSize2D()); }
    public float getDescent() { return font == null ? 0f : (float) metrics().descent(font.getSize2D()); }

    // ---- Shape / PathIterator wiring (outline path) -------------------

    private static final PathIterator EMPTY_PATH_ITERATOR = new PathIterator() {
        @Override public int getWindingRule() { return WIND_NON_ZERO; }
        @Override public boolean isDone() { return true; }
        @Override public void next() { }
        @Override public int currentSegment(float[] coords) { return SEG_CLOSE; }
        @Override public int currentSegment(double[] coords) { return SEG_CLOSE; }
    };

    private static abstract class BaseShape implements Shape {
        @Override public Rectangle getBounds() { return new Rectangle(); }
        @Override public Rectangle2D getBounds2D() { return new Rectangle2D.Double(); }
        @Override public boolean contains(double x, double y) { return false; }
        @Override public boolean contains(Point2D p) { return false; }
        @Override public boolean intersects(double x, double y, double w, double h) { return false; }
        @Override public boolean intersects(Rectangle2D r) { return false; }
        @Override public boolean contains(double x, double y, double w, double h) { return false; }
        @Override public boolean contains(Rectangle2D r) { return false; }
        @Override public PathIterator getPathIterator(AffineTransform at, double flatness) {
            return getPathIterator(at);
        }
    }

    private static final Shape EMPTY_SHAPE = new BaseShape() {
        @Override public PathIterator getPathIterator(AffineTransform at) {
            return EMPTY_PATH_ITERATOR;
        }
    };

    private static final class GlyphShape extends BaseShape {
        private final GlyphOutline.Segment[] segs;
        private final AffineTransform base;   // getOutline(tx)'s transform (may be null)
        GlyphShape(GlyphOutline.Segment[] segs, AffineTransform base) { this.segs = segs; this.base = base; }
        @Override public PathIterator getPathIterator(AffineTransform at) {
            final AffineTransform full;
            if (at == null) full = base;
            else if (base == null) full = at;
            else { full = new AffineTransform(at); full.concatenate(base); }
            return new SegmentIterator(segs, full);
        }
    }

    private static final class SegmentIterator implements PathIterator {
        private final GlyphOutline.Segment[] segs;
        private final AffineTransform tx;     // at composed with base, applied to the points (may be null)
        private int i;
        SegmentIterator(GlyphOutline.Segment[] segs, AffineTransform tx) { this.segs = segs; this.tx = tx; }
        @Override public int getWindingRule() { return WIND_NON_ZERO; }
        @Override public boolean isDone() { return i >= segs.length; }
        @Override public void next() { i++; }
        @Override public int currentSegment(float[] coords) {
            final GlyphOutline.Segment s = segs[i];
            final int n = Math.min(s.coords.length, coords.length);
            for (int k = 0; k < n; k++) coords[k] = s.coords[k];
            if (tx != null && n >= 2) tx.transform(coords, 0, coords, 0, n / 2);
            return s.type;
        }
        @Override public int currentSegment(double[] coords) {
            final GlyphOutline.Segment s = segs[i];
            final int n = Math.min(s.coords.length, coords.length);
            for (int k = 0; k < n; k++) coords[k] = s.coords[k];
            if (tx != null && n >= 2) tx.transform(coords, 0, coords, 0, n / 2);
            return s.type;
        }
    }
}
