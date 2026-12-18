// PROVENANCE: reused from src/main/java/com/example/plantuml/embed/GlyphOutline.java,
// renamed org.plantumlwasm.shim.font.GlyphOutline, adapted to OUR FontMetricsEmbed
// (ftSlotFor) + FreetypeBridge. Category: GLUE.
/*
 * FreeType-backed replacement of java.awt.font.TextLayout.getOutline() -
 * returns a list of PathIterator-compatible segments (SEG_MOVETO /
 * SEG_LINETO / SEG_QUADTO / SEG_CUBICTO / SEG_CLOSE) that the upstream
 * DriverCenteredCharacterSvg passes to svg.drawPathIterator(...). This is
 * the drawing path of the stereotype letters `<< (C,#...) >>`, `(Z)`, `(A)`.
 *
 * Why FreeType and not sfntly: on a real JVM the outline is produced by
 * sun.font.StandardGlyphVector -> libfreetype FT_Load_Glyph. sfntly cannot
 * decompose the outline into a path (it is a parser, not a rasterizer). So
 * we use FreeType for THIS specific path; text metrics stay on sfntly (no
 * regression).
 *
 * Pipeline:
 *   1. FontMetricsEmbed.ftSlotFor(v) guarantees the FT_Face is resident in
 *      slot v.ordinal().
 *   2. ft_get_glyph_index(slot, cp) yields the gid through the cmap.
 *   3. ft_load_glyph_outline(slot, gid, fontSize) calls FT_Load_Glyph
 *      (FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP, like the JDK's getFTOutline,
 *      freetypeScaler.c) then FT_Outline_Decompose, serializes Move/Line/
 *      Quad/Cubic/Close into output_buf, already Y-flipped into the SVG
 *      frame (Y pointing down). Cubics come from OpenType-CFF faces.
 *   4. The records are brought back through the m1->m0 bridge and the
 *      Segment[] expected by the upstream driver is rebuilt.
 */
package org.plantumlwasm.shim.font;

import java.util.HashMap;
import java.util.Map;

import org.teavm.interop.Address;

import org.plantumlwasm.bridge.FreetypeBridge;

public final class GlyphOutline {

    /** PathIterator segment: its type and 0, 2, 4 or 6 coords. */
    public static final class Segment {
        public final int type;
        public final float[] coords;
        Segment(int type, float[] coords) { this.type = type; this.coords = coords; }
    }

    private static final int SEG_MOVETO = 0;
    private static final int SEG_LINETO = 1;
    private static final int SEG_QUADTO = 2;
    private static final int SEG_CUBICTO = 3;
    private static final int SEG_CLOSE  = 4;

    /** Bytes per segment record serialized into output_buf - must match the
     *  layout written by third-party/freetype/shim-emcc.c::emit_segment. */
    private static final int SEGMENT_BYTES = 28;

    private static final Map<String, Segment[]> CACHE = new HashMap<>();
    private static final Segment[] EMPTY = new Segment[0];

    private GlyphOutline() {}

    /** Builds the segment list of a FULL STRING: for each glyph, its
     *  FreeType outline is loaded (already byte-identical to the JDK for an
     *  isolated glyph) and translated by the glyph's accumulated advance on
     *  the X axis (SVG frame, Y down, origin at the baseline). This is the
     *  EPS text path (DriverTextEps -> TextLayout.getOutline(null) ->
     *  vector glyphs).
     *
     *  Positioning: EPS builds its TextLayout on `FileFormat.gg`'s
     *  FontRenderContext, which has `KEY_FRACTIONALMETRICS = ON` (verified
     *  in the pristine jar's `FileFormat.<clinit>`). Under FRACTIONAL
     *  metrics, the JDK `StandardGlyphVector`/`getOutline` places each glyph
     *  at the accumulated unrounded FLOATING advance - exactly our
     *  per-character `FontMetricsEmbed.width` (the SAME sfntly metric which,
     *  summed then rounded, yields the SVG's byte-identical `textLength`).
     *  So the EPS positioning is routed through that floating advance (NOT
     *  the 3.61 linear FreeType advance, NOT the hinted INTEGER charWidth).
     *  Verified on the JDK (DejaVu Sans 14px, fractional FRC, "Alice"): the
     *  glyph X's of the EPS ref = accumulated floating advances + origin,
     *  byte-identical. The outline of each isolated glyph (penX=0) remains
     *  FreeType's (byte-identical to the JDK for an isolated glyph). */
    public static Segment[] buildStringPath(String text, FontMetricsEmbed.Variant variant, double fontSize) {
        return buildStringPath(text, FontMetricsEmbed.forVariant(variant), fontSize);
    }

    /** Per-FACE variant (built-in OR user - render-puml's `fonts` arg): FT
     *  slot + cache key carried by the face (byte-equivalent to the Variant
     *  overload for a built-in face). */
    public static Segment[] buildStringPath(String text, FontMetricsEmbed face, double fontSize) {
        if (text == null || text.isEmpty()) return EMPTY;
        int slot = face.ftSlot();
        FontMetricsEmbed metrics = face;
        java.util.ArrayList<Segment> all = new java.util.ArrayList<>();
        double penX = 0.0;            // origin of the current glyph (px)
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            int gid = FreetypeBridge.ftGetGlyphIndex(slot, cp);
            Segment[] segs = (gid == 0) ? EMPTY : buildGlyph(slot, gid, face.outlineKey(), cp, fontSize);
            // Translation of this glyph's outline by penX.
            float dx = (float) penX;
            for (Segment s : segs) {
                if (s.coords.length == 0) { all.add(s); continue; }
                float[] c = new float[s.coords.length];
                for (int k = 0; k < c.length; k++) c[k] = s.coords[k] + ((k % 2 == 0) ? dx : 0f);
                all.add(new Segment(s.type, c));
            }
            // FLOATING advance (FileFormat.gg's fractional FRC) - byte-exact
            // sfntly metric, unrounded (see the header).
            penX += metrics.width(new String(Character.toChars(cp)), fontSize);
        }
        return all.toArray(new Segment[0]);
    }

    /** Outline of a COMPLEX-text layout (ComplexText.Shaped): the same
     *  glyph ids and USER-unit positions the real TextLayout produces
     *  (bidi + harfbuzz), each glyph outline translated to
     *  (compLoc + posX, posY). This is what TextLayout.getOutline returns
     *  upstream for complex text (DriverTextAsPathG2d's dpi path). */
    public static Segment[] buildComplexPath(FontMetricsEmbed face,
            org.plantumlwasm.shim.font.ComplexText.Shaped shaped, double fontSize) {
        final int slot = face.ftSlot();
        final java.util.ArrayList<Segment> all = new java.util.ArrayList<>();
        for (int g = 0; g < shaped.count(); g++) {
            final int gid = shaped.gids[g];
            if (gid == 0xFFFF || gid == 0) continue;   // INVISIBLE / .notdef-less
            final Segment[] segs = buildGlyphByGid(slot, gid, face.outlineKey(), fontSize);
            final float dx = shaped.compLoc[g] + shaped.posX[g];
            final float dy = shaped.posY[g];
            for (Segment sg : segs) {
                if (sg.coords.length == 0) { all.add(sg); continue; }
                float[] c = new float[sg.coords.length];
                for (int k = 0; k < c.length; k++)
                    c[k] = sg.coords[k] + ((k % 2 == 0) ? dx : dy);
                all.add(new Segment(sg.type, c));
            }
        }
        return all.toArray(new Segment[0]);
    }

    /** Outline of a glyph BY ID via FreeType, cached by (face key, gid, size). */
    private static Segment[] buildGlyphByGid(int slot, int gid, String faceKey, double fontSize) {
        final String key = faceKey + "|g" + gid + "|" + Double.doubleToLongBits(fontSize);
        Segment[] cached = CACHE.get(key);
        if (cached != null) return cached;
        int nSegs = FreetypeBridge.ftLoadGlyphOutline(slot, gid, fontSize);
        if (nSegs <= 0) { CACHE.put(key, EMPTY); return EMPTY; }
        int totalBytes = nSegs * SEGMENT_BYTES;
        byte[] buf = new byte[totalBytes];
        FreetypeBridge.bridgeFtOut(Address.ofData(buf).toInt(), FreetypeBridge.ftOutputBuf(), totalBytes);
        Segment[] out = decode(buf, nSegs);
        CACHE.put(key, out);
        return out;
    }

    /** Outline of an isolated glyph via FreeType, cached by
     *  (face key, codepoint, size). */
    private static Segment[] buildGlyph(int slot, int gid, String faceKey, int cp, double fontSize) {
        final String key = faceKey + "|" + cp + "|" + Double.doubleToLongBits(fontSize);
        Segment[] cached = CACHE.get(key);
        if (cached != null) return cached;
        int nSegs = FreetypeBridge.ftLoadGlyphOutline(slot, gid, fontSize);
        if (nSegs <= 0) { CACHE.put(key, EMPTY); return EMPTY; }
        int totalBytes = nSegs * SEGMENT_BYTES;
        byte[] buf = new byte[totalBytes];
        FreetypeBridge.bridgeFtOut(Address.ofData(buf).toInt(), FreetypeBridge.ftOutputBuf(), totalBytes);
        Segment[] out = decode(buf, nSegs);
        CACHE.put(key, out);
        return out;
    }

    /** Builds the segment list (PathIterator equivalent) for a codepoint,
     *  scaled to `fontSize` pixels, in the SVG frame (Y down). */
    public static Segment[] buildPath(int codepoint, FontMetricsEmbed.Variant variant, double fontSize) {
        return buildPath(codepoint, FontMetricsEmbed.forVariant(variant), fontSize);
    }

    /** Per-FACE variant (built-in OR user). */
    public static Segment[] buildPath(int codepoint, FontMetricsEmbed face, double fontSize) {
        final String key = face.outlineKey() + "|" + codepoint + "|" + Double.doubleToLongBits(fontSize);
        Segment[] cached = CACHE.get(key);
        if (cached != null) return cached;

        int slot = face.ftSlot();
        int gid = FreetypeBridge.ftGetGlyphIndex(slot, codepoint);
        if (gid == 0) {
            CACHE.put(key, EMPTY);
            return EMPTY;
        }
        int nSegs = FreetypeBridge.ftLoadGlyphOutline(slot, gid, fontSize);
        if (nSegs <= 0) {
            CACHE.put(key, EMPTY);
            return EMPTY;
        }

        int totalBytes = nSegs * SEGMENT_BYTES;
        byte[] buf = new byte[totalBytes];
        FreetypeBridge.bridgeFtOut(
                Address.ofData(buf).toInt(),
                FreetypeBridge.ftOutputBuf(),
                totalBytes);

        Segment[] out = decode(buf, nSegs);
        CACHE.put(key, out);
        return out;
    }

    /** Decodes the records (int32 type + 6 floats) emitted by the FT shim. */
    private static Segment[] decode(byte[] buf, int nSegs) {
        Segment[] out = new Segment[nSegs];
        for (int i = 0; i < nSegs; i++) {
            final int p = i * SEGMENT_BYTES;
            final int type = readInt(buf, p);
            final float[] v = new float[6];
            for (int k = 0; k < 6; k++) v[k] = readFloat(buf, p + 4 + 4 * k);
            switch (type) {
                case SEG_MOVETO:
                case SEG_LINETO:
                    out[i] = new Segment(type, new float[]{v[0], v[1]});
                    break;
                case SEG_QUADTO:
                    out[i] = new Segment(type, new float[]{v[0], v[1], v[2], v[3]});
                    break;
                case SEG_CUBICTO:
                    out[i] = new Segment(type, v);
                    break;
                case SEG_CLOSE:
                default:
                    out[i] = new Segment(SEG_CLOSE, new float[0]);
                    break;
            }
        }
        return out;
    }

    private static int readInt(byte[] b, int o) {
        return (b[o] & 0xff)
             | ((b[o + 1] & 0xff) << 8)
             | ((b[o + 2] & 0xff) << 16)
             | ((b[o + 3] & 0xff) << 24);
    }

    private static float readFloat(byte[] b, int o) {
        return Float.intBitsToFloat(readInt(b, o));
    }
}
