// PROVENANCE: linking shim (concrete impl of the ABRIDGED jdk21 GlyphVector
// PORT), modeled on TextLayout.getOutline (FreeType GlyphOutline). Category: GLUE.
/*
 * Concrete impl of java.awt.font.GlyphVector, reached by ditaa
 * (FontMeasurer.getZHeight: font.createGlyphVector(frc, "Z")
 * .getOutline().getBounds().getHeight()).
 *
 * getOutline() must return a Shape whose getBounds() is BYTE-IDENTICAL to
 * the JDK's: the FreeType segments (GlyphOutline, FT_LOAD_NO_HINTING |
 * FT_LOAD_NO_BITMAP like the JDK's getFTOutline, Y already flipped into the
 * device frame) are materialized into a GeneralPath - the VERBATIM
 * jdk-25.0.5-ga port - whose getBounds()/getBounds2D() reproduces the modern
 * JDK's tight bounds (curve extrema, JDK-8176501) with no home-grown
 * arithmetic. StandardGlyphVector.getOutline also builds a WIND_NON_ZERO
 * GeneralPath (the ctor's default value).
 *
 * The other abstract members of the abridged port (Batik SVGFont path,
 * never reached) fail loudly.
 */
package org.plantumlwasm.shim.java_awt.font;

import org.plantumlwasm.shim.font.FontMetricsEmbed;
import org.plantumlwasm.shim.font.GlyphOutline;
import org.plantumlwasm.shim.java_awt.Font;
import org.plantumlwasm.shim.java_awt.Shape;
import org.plantumlwasm.shim.java_awt_geom.AffineTransform;
import org.plantumlwasm.shim.java_awt_geom.GeneralPath;
import org.plantumlwasm.shim.java_awt_geom.Point2D;
import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public final class FtGlyphVector extends GlyphVector {

    private final Font font;
    private final String text;

    public FtGlyphVector(Font font, String text) {
        this.font = font;
        this.text = text == null ? "" : text;
    }

    @Override
    public Shape getOutline() {
        final GeneralPath gp = new GeneralPath();
        if (font == null || text.isEmpty()) return gp;
        final FontMetricsEmbed face =
                FontMetricsEmbed.resolve(font.getFamily(), font.getStyle());
        final int len = text.length();
        final GlyphOutline.Segment[] segs;
        if (len == 1 || (len == 2 && Character.isHighSurrogate(text.charAt(0)))) {
            segs = GlyphOutline.buildPath(text.codePointAt(0), face, font.getSize2D());
        } else {
            segs = GlyphOutline.buildStringPath(text, face, font.getSize2D());
        }
        for (GlyphOutline.Segment s : segs) {
            switch (s.type) {
                case 0: gp.moveTo(s.coords[0], s.coords[1]); break;                       // SEG_MOVETO
                case 1: gp.lineTo(s.coords[0], s.coords[1]); break;                       // SEG_LINETO
                case 2: gp.quadTo(s.coords[0], s.coords[1], s.coords[2], s.coords[3]); break; // SEG_QUADTO
                case 3: gp.curveTo(s.coords[0], s.coords[1], s.coords[2], s.coords[3],
                                   s.coords[4], s.coords[5]); break;                      // SEG_CUBICTO
                case 4: gp.closePath(); break;                                            // SEG_CLOSE
                default: throw new UnsupportedOperationException("segment " + s.type);
            }
        }
        return gp;
    }

    @Override public int getNumGlyphs() { throw new UnsupportedOperationException(); }
    @Override public int getGlyphCode(int glyphIndex) { throw new UnsupportedOperationException(); }
    @Override public Shape getGlyphOutline(int glyphIndex) { throw new UnsupportedOperationException(); }
    @Override public GlyphMetrics getGlyphMetrics(int glyphIndex) { throw new UnsupportedOperationException(); }
    @Override public Point2D getGlyphPosition(int glyphIndex) { throw new UnsupportedOperationException(); }
    @Override public Rectangle2D getVisualBounds() { throw new UnsupportedOperationException(); }
    @Override public Rectangle2D getLogicalBounds() { throw new UnsupportedOperationException(); }
    @Override public Shape getOutline(float x, float y) { throw new UnsupportedOperationException(); }
    @Override public void setGlyphPosition(int glyphIndex, Point2D newPos) { throw new UnsupportedOperationException(); }
    @Override public void setGlyphTransform(int glyphIndex, AffineTransform t) { throw new UnsupportedOperationException(); }
    @Override public AffineTransform getGlyphTransform(int glyphIndex) { throw new UnsupportedOperationException(); }
}
