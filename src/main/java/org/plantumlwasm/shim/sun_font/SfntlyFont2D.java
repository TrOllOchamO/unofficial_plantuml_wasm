// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Concrete Font2D backed by the embedded DejaVu Sans faces via sfntly
 * (org.plantumlwasm.shim.font.FontMetricsEmbed). This is the bridge
 * between OpenJDK's ported FontDesignMetrics (which wants a Font2D +
 * StrikeMetrics + per-codepoint advance widths) and our sfntly-based
 * FontMetricsEmbed (which actually reads the TTF tables). Single singleton -
 * the family is fixed (DejaVu Sans); the bold/italic style bits select the
 * face inside the strike (see SfntlyFontStrike -> FontMetricsEmbed.forStyle).
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt.Font;
import org.plantumlwasm.shim.java_awt.font.FontRenderContext;

public final class SfntlyFont2D extends Font2D {

    public static final SfntlyFont2D INSTANCE = new SfntlyFont2D();

    /** No-op kept for API compatibility with the old FontAccess path. */
    public static void ensureInit() {}

    private final Font2DHandle singletonHandle;

    private SfntlyFont2D() {
        this.singletonHandle = new Font2DHandle(this);
        this.handle = singletonHandle;
        try { FontAccess.setFontAccess(new FontAccessImpl()); }
        catch (Throwable t) { /* unreachable */ }
    }

    @Override
    public FontStrike getStrike(Font font, FontRenderContext frc) {
        // A strike is family+style+size dependent. Two families are embedded
        // (DejaVu Sans / Sans Mono); the font family name + bold/italic style
        // bits + the point size select among the eight faces. On the PlantUML
        // corpus there are ~5 sizes × 4 styles × 2 families max, so a plain
        // keyed cache is plenty. The family flows from PlantUML's UFont:
        // monospace text reaches us as Font("Monospaced"|"Courier", ...).
        float size = font.getSize2D();
        int style = font.getStyle();
        // The JDK strike's desc carries the FRC's aa/fm: fm OFF =>
        // GRID-FITTED advances (ditaa FontMeasurer), fm ON => linear
        // (plantuml, FileFormat.gg). null frc (internal calls) => linear,
        // unchanged.
        boolean fm = frc == null || frc.usesFractionalMetrics();
        boolean aa = frc != null && frc.isAntiAliased();
        return SfntlyFontStrike.get(size, style, font.getName(), fm, aa);
    }

    /** TrueTypeFont.getStyleMetrics behavior: strikethrough/underline from
     *  the face's OS/2 + post tables (verbatim math in
     *  FontMetricsEmbed.styleMetrics); the face is resolved from the font's
     *  family/style, since this Font2D is a singleton. */
    @Override
    public void getStyleMetrics(Font font, float[] metrics, int offset) {
        org.plantumlwasm.shim.font.FontMetricsEmbed
                .resolve(font.getName(), font.getStyle())
                .styleMetrics(font.getSize2D(), metrics, offset);
    }

    @Override
    public String getFontName(java.util.Locale l) { return "DejaVu Sans"; }
    @Override
    public String getFamilyName(java.util.Locale l) { return "DejaVu Sans"; }
    @Override
    public String getPostscriptName() { return "DejaVuSans"; }

    @Override
    public int getNumGlyphs() {
        return 1 << 16;
    }

    @Override
    public int charToGlyph(int cp) {
        return cp;
    }

    @Override
    public boolean canDisplay(int cp) {
        return true;
    }

    private static final class FontAccessImpl extends FontAccess {
        @Override public Font2D getFont2D(Font font) { return INSTANCE; }
        @Override public void setFont2D(Font font, Font2DHandle h) {}
        @Override public void setCreatedFont(Font font) {}
        @Override public boolean isCreatedFont(Font font) { return false; }
        @Override public Font2DHandle getFont2DHandle(Font font) {
            return INSTANCE.singletonHandle;
        }
    }
}
