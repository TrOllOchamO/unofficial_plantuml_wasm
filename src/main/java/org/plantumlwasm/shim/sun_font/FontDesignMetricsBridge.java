// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Small bridge separating java.awt.Font from sun.font.FontDesignMetrics
 * to avoid a javac forward-reference cycle at class-init time. Font calls
 * this bridge; the bridge calls the ported OpenJDK FontDesignMetrics
 * exactly the way upstream java.awt.Font.getStringBounds does.
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt.Font;
import org.plantumlwasm.shim.java_awt.font.FontRenderContext;
import org.plantumlwasm.shim.java_awt.font.LineMetrics;
import org.plantumlwasm.shim.java_awt_geom.AffineTransform;
import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public final class FontDesignMetricsBridge {

    private static final AffineTransform IDENTITY = new AffineTransform();

    private FontDesignMetricsBridge() {}

    /** Mirrors java.awt.Font.getStringBounds(char[], int, int, FontRenderContext).
     *  Upstream dispatches to FontDesignMetrics.getSimpleBounds on the
     *  fast path and to TextLayout when the text is "complex" (Arabic
     *  shaping, Indic clusters, surrogate pairs for supplementary plane
     *  codepoints, ...) - see Font.java:2614 in jdk21u. We don't ship a
     *  working TextLayout, so the complex branch routes to
     *  FontDesignMetrics.getCodePointBounds (a SHADOW DELTA) -
     *  numerical result equivalent for non-shaping scripts. */
    /** PRIMITIVE accessors for RasterGraphics2D.getFontMetrics (the "real
     *  JDK" world): the two worlds only meet through INVOCATION (String/
     *  int), never through casts/instanceof of shim types (checkcast
     *  constants not remapped by TeaVM -> CCE). All values come from the
     *  VERBATIM FontDesignMetrics port (roundingUpValue 0.95f, stringWidth
     *  0.5, getLeading by difference) - no arithmetic rewritten here. */
    /** FLOAT size (ditaa FontMeasurer's deriveFont x.5: an int truncated
     *  and skewed ascent/width by 1 px at fractional sizes) + the calling
     *  g2d's FRC, like SunGraphics2D.getFontMetrics(f), which freezes the
     *  current FRC into the returned FontDesignMetrics. */
    public static int awtAscent(String family, int style, float size, boolean fm, boolean aa) {
        return FontDesignMetrics.getMetrics(fontOf(family, style, size),
                new FontRenderContext(IDENTITY, aa, fm)).getAscent();
    }

    public static int awtDescent(String family, int style, float size, boolean fm, boolean aa) {
        return FontDesignMetrics.getMetrics(fontOf(family, style, size),
                new FontRenderContext(IDENTITY, aa, fm)).getDescent();
    }

    public static int awtLeading(String family, int style, float size, boolean fm, boolean aa) {
        return FontDesignMetrics.getMetrics(fontOf(family, style, size),
                new FontRenderContext(IDENTITY, aa, fm)).getLeading();
    }

    public static int awtStringWidth(String family, int style, float size, String str,
                                     boolean fm, boolean aa) {
        return FontDesignMetrics.getMetrics(fontOf(family, style, size),
                new FontRenderContext(IDENTITY, aa, fm)).stringWidth(str);
    }

    private static Font fontOf(String family, int style, float size) {
        return new Font(family, style, (int) size).deriveFont(size);
    }

    public static Rectangle2D stringBounds(Font f, String str, FontRenderContext frc) {
        if (frc == null) frc = new FontRenderContext(IDENTITY, false, false);
        char[] chars = str.toCharArray();
        FontDesignMetrics m = FontDesignMetrics.getMetrics(f, frc);
        if (FontUtilities.isComplexText(chars, 0, chars.length)) {
            return m.getCodePointBounds(str);
        }
        return m.getSimpleBounds(chars, 0, chars.length);
    }

    /** Mirrors java.awt.Font.getLineMetrics(String, FontRenderContext) which
     *  populates a FontLineMetrics via Font2D.getFontMetrics(Font, AT, ..., float[8]). */
    public static LineMetrics lineMetrics(Font f, String str, FontRenderContext frc) {
        if (frc == null) frc = new FontRenderContext(IDENTITY, false, false);
        float[] m = new float[8];
        FontUtilities.getFont2D(f).getFontMetrics(f, IDENTITY,
                frc.getAntiAliasingHint(), frc.getFractionalMetricsHint(), m);
        float ascent = m[0];
        float descent = m[1];
        float leading = m[2];
        float height = ascent + descent + leading;
        float[] baselineOffsets = { 0f, (descent / 2f - ascent) / 2f, -ascent };
        CoreMetrics cm = new CoreMetrics(ascent, descent, leading, height, 0,
                baselineOffsets, m[4], m[5], m[6], m[7], 0f, 0f);
        FontLineMetrics flm = new FontLineMetrics(str == null ? 0 : str.length(), cm, frc);
        return flm;
    }
}
