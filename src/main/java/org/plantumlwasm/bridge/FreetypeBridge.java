// PROVENANCE: reused from src/main/java/com/example/FreetypeBridge.java,
// renamed org.plantumlwasm.bridge.FreetypeBridge and reduced to the subset
// needed by the circled-char path's mono raster. Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the
 * Emscripten-compiled freetype module (memory 1) after wasm-merge.
 *
 *   - `freetype.*`   -> Emscripten exports of freetype-emcc.wasm
 *   - `bridge.ft_in` -> synthetic stub, rewritten by build-tools/WatSurgery.java
 *                      (postprocess) into `memory.copy 1 0` (plantuml -> freetype)
 *   - `bridge.ft_out`-> rewritten into `memory.copy 0 1` (freetype -> plantuml)
 *
 * Unlike the reference (where FreeType also replaced sfntly for metrics),
 * v1.4 used FreeType ONLY to rasterize a glyph as a MONO bitmap
 * (FT_LOAD_TARGET_MONO + FT_RENDER_MODE_MONO), the circled-char path's sole
 * need (UnusedSpace, Chebyshev center); text metrics were computed by
 * sfntly (shim/sun_font/*). The imported API surface has since grown with
 * the PNG pipeline (gray rasters, hinted advances - see the methods below).
 *
 * Slot management: each FontMetricsEmbed.Variant occupies the FT slot of
 * index = its ordinal (see third-party/freetype/shim-emcc.c, MAX_FACES).
 * ft_face_load is called once per Variant on first use; the FT_Face stays
 * resident and reused.
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Import;

public final class FreetypeBridge {

    private FreetypeBridge() {}

    @Import(name = "ft_init", module = "freetype")
    public static native int ftInit();

    /** Ensures the TTF scratch buffer holds len bytes; returns its address.
     *  Allocated on demand (no static 16 MB buffer). */
    @Import(name = "ft_input_reserve", module = "freetype")
    public static native int ftInputReserve(int len);

    @Import(name = "ft_output_buf", module = "freetype")
    public static native int ftOutputBuf();

    @Import(name = "ft_face_load", module = "freetype")
    public static native int ftFaceLoad(int slot, int ttfLen);

    @Import(name = "ft_get_glyph_index", module = "freetype")
    public static native int ftGetGlyphIndex(int slot, int codepoint);

    @Import(name = "ft_get_advance_16_16", module = "freetype")
    public static native int ftGetAdvance16_16(int slot, int gid, double sizeInPixels);

    /** GRID-FITTED 26.6 advance (v35 hinting, mono=1 when aa off) - the path
     *  of the JDK's FileFontStrike.getGlyphAdvance in INTEGER metrics (fm
     *  off), exercised by ditaa (FontMeasurer + text rendering). */
    @Import(name = "ft_get_hinted_advance_26_6", module = "freetype")
    public static native int ftGetHintedAdvance26_6(int slot, int gid, double sizeInPixels, int mono);

    @Import(name = "ft_render_glyph_bitmap", module = "freetype")
    public static native int ftRenderGlyphBitmap(int slot, int gid, double sizeInPixels);

    /**
     * Rasterizes a glyph as a HINTED 8-bpp GRAY bitmap (FT_LOAD_DEFAULT |
     * FT_LOAD_TARGET_NORMAL then FT_RENDER_MODE_NORMAL), reproducing the
     * JDK's {@code Graphics2D.drawString} path (sun.font -> libfreetype,
     * {@code smooth} module) for antialiased PNG rendering. The result is
     * written into {@code ft_output_buf}: 16-byte header (bitmapLeft,
     * bitmapTop, w, h as little-endian int32) then w*h coverage bytes
     * 0..255. Returns the total number of bytes written, or negative on
     * error.
     */
    @Import(name = "ft_render_glyph_gray", module = "freetype")
    public static native int ftRenderGlyphGray(int slot, int gid, double sizeInPixels);

    /**
     * Rasterizes a glyph as a HINTED 8-bpp GRAY bitmap (FT_LOAD_DEFAULT |
     * FT_LOAD_NO_BITMAP | FT_LOAD_TARGET_NORMAL, WITHOUT FT_LOAD_NO_HINTING),
     * reproducing the JDK's gray-AA path for TEXT_AA_ON + INTEGER metrics
     * (KEY_FRACTIONALMETRICS=OFF). Used by the FIRST circled-char spot
     * (DriverCenteredCharacterG2d sets no text hint => the default
     * FM=Integer still active until DriverTextG2d sets it to ON). Same
     * output layout as {@link #ftRenderGlyphGray}.
     */
    @Import(name = "ft_render_glyph_gray_hinted", module = "freetype")
    public static native int ftRenderGlyphGrayHinted(int slot, int gid, double sizeInPixels,
                                                     int fracX26_6, int fracY26_6);

    @Import(name = "ft_render_glyph_gray_tx", module = "freetype")
    public static native int ftRenderGlyphGrayTx(int slot, int gid, int ptsz26_6,
            int xx, int xy, int yx, int yy);

    @Import(name = "ft_load_glyph_outline", module = "freetype")
    public static native int ftLoadGlyphOutline(int slot, int gid, double sizeInPixels);

    /** plantuml (m0) -> freetype (m1). Rewritten into `memory.copy 1 0`. */
    @Import(name = "ft_in", module = "bridge")
    public static native void bridgeFtIn(int dstM1, int srcM0, int len);

    /** freetype (m1) -> plantuml (m0). Rewritten into `memory.copy 0 1`. */
    @Import(name = "ft_out", module = "bridge")
    public static native void bridgeFtOut(int dstM0, int srcM1, int len);
}
