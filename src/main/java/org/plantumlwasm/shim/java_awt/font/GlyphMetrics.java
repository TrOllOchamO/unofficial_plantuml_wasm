// PROVENANCE: linking shim (OpenJDK21 java.awt signatures, our implementation). Category: GLUE.
/*
 * Stub for java.awt.font.GlyphMetrics. Same path as GlyphVector - Batik
 * svggen reads getAdvance + getBounds2D when emitting per-glyph SVG <glyph>
 * elements, but the path doesn't fire on our render. Type-resolvable surface
 * only.
 */
package org.plantumlwasm.shim.java_awt.font;

import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public final class GlyphMetrics {
    public static final byte STANDARD = 0;
    public static final byte LIGATURE = 1;
    public static final byte COMBINING = 2;
    public static final byte COMPONENT = 3;
    public static final byte WHITESPACE = 4;

    private final float advance;
    private final Rectangle2D bounds;
    private final byte glyphType;

    public GlyphMetrics(float advance, Rectangle2D bounds, byte glyphType) {
        this.advance = advance;
        this.bounds = bounds;
        this.glyphType = glyphType;
    }

    public GlyphMetrics(boolean horizontal, float advanceX, float advanceY,
                        Rectangle2D bounds, byte glyphType) {
        this.advance = horizontal ? advanceX : advanceY;
        this.bounds = bounds;
        this.glyphType = glyphType;
    }

    public float getAdvance() { return advance; }
    public float getAdvanceX() { return advance; }
    public float getAdvanceY() { return 0f; }
    public Rectangle2D getBounds2D() { return bounds; }
    public float getLSB() { return 0f; }
    public float getRSB() { return 0f; }
    public int getType() { return glyphType; }
    public boolean isStandard() { return glyphType == STANDARD; }
    public boolean isLigature() { return glyphType == LIGATURE; }
    public boolean isCombining() { return glyphType == COMBINING; }
    public boolean isComponent() { return glyphType == COMPONENT; }
    public boolean isWhitespace() { return glyphType == WHITESPACE; }
}
