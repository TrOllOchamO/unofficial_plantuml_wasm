// PROVENANCE: our own code (glue), modelled on JpegBridge. Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the LaTeX
 * text-measurement module harfbuzz-emcc.wasm (memory mH, after wasm-merge).
 * Same play as JpegBridge/FreetypeBridge/ZlibBridge:
 *
 *   - `harfbuzz.*`     -> Emscripten exports of harfbuzz-emcc.wasm
 *   - `bridge.hb_in`   -> synthetic stub rewritten by the postprocess
 *                         (build-tools/WatSurgery.java) into `memory.copy mH 0`
 *                         (plantuml -> harfbuzz)
 *   - `bridge.hb_out`  -> rewritten into `memory.copy 0 mH` (harfbuzz -> plantuml)
 *
 * The module bakes in the four Latin Modern faces and measures a UTF-8 string
 * exactly as XeTeX would (see third-party/harfbuzz/shim.c): it replaces the
 * xelatex subprocess that StringBounderTikz drives through LatexManager, which
 * WASI cannot spawn. Merged only when feature.format.latex is on and the wasm
 * imports "harfbuzz" (else this class is tree-shaken).
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Address;
import org.teavm.interop.Import;

public final class HbBridge {

    private HbBridge() {}

    @Import(name = "hb_text_in", module = "harfbuzz")
    static native int hbTextIn();

    @Import(name = "hb_text_capacity", module = "harfbuzz")
    static native int hbTextCapacity();

    @Import(name = "hb_out", module = "harfbuzz")
    static native int hbOut();

    /** Measure text_buf[0..len) with face (0 regular, 1 bold, 2 italic,
     *  3 bolditalic); italicOrBold=1 adds the last glyph's italic correction
     *  (when styleText wraps in \textit and/or \textbf). Writes [w,h,d] (sp)
     *  to the module out buffer. */
    @Import(name = "hb_measure", module = "harfbuzz")
    static native int hbMeasure(int len, int face, int italicOrBold);

    /** plantuml (m0) -> harfbuzz (mH). Rewritten into `memory.copy mH 0`. */
    @Import(name = "hb_in", module = "bridge")
    static native void bridgeHbIn(int dstMH, int srcM0, int len);

    /** harfbuzz (mH) -> plantuml (m0). Rewritten into `memory.copy 0 mH`. */
    @Import(name = "hb_out", module = "bridge")
    static native void bridgeHbOut(int dstM0, int srcMH, int len);

    /* ---- JDK TextLayout shaping (complex-text raster parity) ----
     * Mirrors openjdk jdk_hb_shape (HBShaper_Panama.c): the shim replicates
     * the hb-jdk font funcs (strike advances, INVISIBLE glyph, MONOTONE
     * clusters, -kern/-liga default features). See third-party/harfbuzz/
     * shim.c. Only referenced under BuildConfig.FORMAT_PNG (complex raster
     * path); tree-shaken otherwise. */

    @Import(name = "jdk_load_font", module = "harfbuzz")
    static native int jdkLoadFontN(int slot, int len);

    @Import(name = "jdk_shape", module = "harfbuzz")
    static native int jdkShapeN(int slot, int nUnits, int offset, int limit,
                                int script, int rtl, int kern, int liga, int ptSizeFixed);

    @Import(name = "jdk_out", module = "harfbuzz")
    static native int jdkOut();

    /** Loads a face for JDK shaping into the module (slot 0..23). */
    public static void loadJdkFont(int slot, byte[] ttf) {
        if (ttf.length > hbTextCapacity())
            throw new IllegalArgumentException("font too large for hb module: " + ttf.length);
        bridgeHbIn(hbTextIn(), Address.ofData(ttf).toInt(), ttf.length);
        int rc = jdkLoadFontN(slot, ttf.length);
        if (rc != 0)
            throw new IllegalStateException("hb jdk_load_font failed: rc=" + rc);
    }

    /** Shapes one directional run; returns [count][gid,cluster,xa,ya,xo,yo]*
     *  (raw hb 16.16 fixed values, HBShaper contract). */
    public static int[] shapeRun(int slot, char[] utf16, int offset, int limit,
                                 int scriptTag, boolean rtl, float ptSize) {
        final byte[] units = new byte[utf16.length * 2];
        for (int i = 0; i < utf16.length; i++) {
            units[2 * i] = (byte) utf16[i];
            units[2 * i + 1] = (byte) (utf16[i] >> 8);
        }
        bridgeHbIn(hbTextIn(), Address.ofData(units).toInt(), units.length);
        int count = jdkShapeN(slot, utf16.length, offset, limit, scriptTag,
                rtl ? 1 : 0, 0, 0, (int) (ptSize * 65536.0f));
        if (count < 0)
            throw new IllegalStateException("hb jdk_shape failed: rc=" + count);
        final byte[] raw = new byte[4 + 24 * count];
        bridgeHbOut(Address.ofData(raw).toInt(), jdkOut(), raw.length);
        final int[] rec = new int[1 + 6 * count];
        for (int i = 0; i < rec.length; i++) rec[i] = u32(raw, 4 * i);
        return rec;
    }

    /** Box dimensions in TeX scaled points (1pt = 65536sp). */
    public static final class WHD {
        public final int width, height, depth;
        WHD(int w, int h, int d) { width = w; height = h; depth = d; }
    }

    /** Measure a UTF-8 label the way xelatex measures styleText(font, text). */
    public static WHD measure(byte[] utf8, int face, boolean italicOrBold) {
        if (utf8.length > hbTextCapacity())
            throw new IllegalArgumentException("latex text too large: " + utf8.length);
        bridgeHbIn(hbTextIn(), Address.ofData(utf8).toInt(), utf8.length);
        hbMeasure(utf8.length, face, italicOrBold ? 1 : 0);
        final byte[] out = new byte[12];
        bridgeHbOut(Address.ofData(out).toInt(), hbOut(), 12);
        return new WHD(u32(out, 0), u32(out, 4), u32(out, 8));
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8
                | (b[o + 2] & 0xff) << 16 | (b[o + 3] & 0xff) << 24;
    }
}
