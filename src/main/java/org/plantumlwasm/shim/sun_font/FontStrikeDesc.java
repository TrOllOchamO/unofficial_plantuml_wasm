// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.FontStrikeDesc.
 *
 * Upstream FontStrikeDesc is 266 LOC of descriptor maths (device tx *
 * glyph tx composition, antialiasing-hint resolution, LCD hint cascade).
 * None of that affects FontDesignMetrics.getSimpleBounds - the descriptor
 * is used to *cache* strikes in Font2D's strikeMap, which we bypass in
 * SfntlyFont2D.getStrike by returning a single pre-built strike.
 *
 * So the shim is a trivial data holder. A few fields stay public because
 * upstream code (Font.getItalicAngle, TextLayout paths) reads them.
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt_geom.AffineTransform;

public class FontStrikeDesc {

    public static final int TYPE_NONE    = 0;
    public static final int TYPE_AA      = 1;
    public static final int TYPE_LCD     = 2;
    public static final int TYPE_GASP    = 3;

    public AffineTransform devTx;
    public AffineTransform glyphTx;
    public int fmHintValue;
    public int aaHintValue;
    public int style;

    public FontStrikeDesc() {
        this.devTx = new AffineTransform();
        this.glyphTx = new AffineTransform();
    }

    public FontStrikeDesc(AffineTransform devTx, AffineTransform glyphTx,
                          int style, int aaHintValue, int fmHintValue) {
        this.devTx = devTx;
        this.glyphTx = glyphTx;
        this.style = style;
        this.aaHintValue = aaHintValue;
        this.fmHintValue = fmHintValue;
    }

    @Override
    public int hashCode() {
        return aaHintValue * 31 + fmHintValue * 7 + style;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof FontStrikeDesc)) return false;
        FontStrikeDesc o = (FontStrikeDesc) obj;
        return o.aaHintValue == aaHintValue
                && o.fmHintValue == fmHintValue
                && o.style == style;
    }
}
