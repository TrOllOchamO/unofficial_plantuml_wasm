// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.FontStrike.
 *
 * Upstream FontStrike is an abstract class defining the surface glyph
 * rasterizers implement: advance widths, outline queries, metrics, image
 * lookups. FontDesignMetrics.getSimpleBounds / charsWidth only call
 * getCodePointAdvance(int) and getFontMetrics() - so we pare the
 * interface down to just those two hot paths plus a handful of trivial
 * accessors that keep method-override compatibility with subclasses.
 *
 * Our concrete impl is com.example.plantuml.embed.SfntlyFontStrike
 * (sfntly-backed), which extends this class.
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt_geom.Point2D;
import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public abstract class FontStrike {

    protected FontStrikeDesc desc;
    protected StrikeMetrics strikeMetrics;

    public FontStrikeDesc getDesc() { return desc; }

    /** The advance width of a single codepoint in pixels, derived from the
     *  font's hmtx table scaled by the strike's point size. */
    public abstract float getCodePointAdvance(int cp);

    /** Ascent / descent / leading / max-advance as a StrikeMetrics. */
    public abstract StrikeMetrics getFontMetrics();

    /** Optional: glyph outline bounds. Returns a zero rect on our path. */
    public Rectangle2D.Float getGlyphOutlineBounds(int glyphCode) {
        return new Rectangle2D.Float();
    }

    public Point2D.Float getGlyphMetrics(int glyphCode) {
        return new Point2D.Float(getCodePointAdvance(glyphCode), 0f);
    }

    public Point2D.Float getCharMetrics(char ch) {
        return new Point2D.Float(getCodePointAdvance(ch), 0f);
    }

    public int getNumGlyphs() { return 0; }
}
