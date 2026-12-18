// PROVENANCE: new module (extension 4: brotli-compressed resources),
// modeled on ZlibBridge / JpegBridge. Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the
 * Emscripten-compiled brotli DECODER (google/brotli v1.1.0,
 * third-party/brotli/brotli-emcc.wasm) after wasm-merge.
 *
 *   - `brotli.*`         -> Emscripten exports of brotli-emcc.wasm
 *   - `bridge.brotli_in`  -> synthetic stub rewritten at postprocess
 *                           (WatSurgery) into `memory.copy mBR 0`
 *                           (plantuml -> brotli)
 *   - `bridge.brotli_out` -> rewritten into `memory.copy 0 mBR` (brotli -> plantuml)
 *
 * WHY: the embedded resources (stdlib `.spm`, DejaVu fonts, archimate
 * sprites, openiconic, emoji, i18n) are stored brotli-COMPRESSED to shrink
 * the wasm (see extension 4). Upstream decompresses through the PURE-JAVA
 * org.brotli port (BrotliInputStream), which FAILS under TeaVM-WASI
 * ("Brotli stream decoding failed", a 64-bit arithmetic bug). So we decode
 * through the OFFICIAL C brotli decoder (large-window streaming),
 * byte-identical to the reference (verified 99/99 stdlib .spm).
 *
 * mBR (brotli's memory index) is DYNAMIC (PostprocessDriver.java from the
 * merged modules); the @Import being name-based, the runtime is correct
 * whatever mBR. brotli is only merged if the TeaVM wasm imports the
 * "brotli" module (otherwise BrotliBridge is tree-shaken and 0 brotli-wasm
 * symbols are embedded).
 *
 * Protocol: copy the compressed bytes into input_buf via bridgeBrotliIn,
 * call brotliDecode(len), read back output_buf[0..ret).
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Address;
import org.teavm.interop.Import;

public final class BrotliBridge {

    private BrotliBridge() {}

    /** Ensures the input buffer holds len bytes; returns its address (or 0).
     *  Allocated on demand (brotli keeps no static buffer). */
    @Import(name = "brotli_input_reserve", module = "brotli")
    public static native int brotliInputReserve(int len);

    /** Address / length of the decompressed output (valid after brotli_decode). */
    @Import(name = "brotli_output_ptr", module = "brotli")
    public static native int brotliOutputPtr();

    @Import(name = "brotli_output_len", module = "brotli")
    public static native int brotliOutputLen();

    /** Decodes the reserved input[0..inLen) (a brotli stream). Returns the
     *  decompressed size (bytes at brotli_output_ptr), or a negative code
     *  (-1 inLen, -2 decode failure, -3 decoder alloc, -4 out-of-memory). */
    @Import(name = "brotli_decode", module = "brotli")
    public static native int brotliDecode(int inLen);

    /** plantuml (m0) -> brotli (mBR). Rewritten into `memory.copy mBR 0`. */
    @Import(name = "brotli_in", module = "bridge")
    public static native void bridgeBrotliIn(int dstMBR, int srcM0, int len);

    /** brotli (mBR) -> plantuml (m0). Rewritten into `memory.copy 0 mBR`. */
    @Import(name = "brotli_out", module = "bridge")
    public static native void bridgeBrotliOut(int dstM0, int srcMBR, int len);

    /**
     * Decompresses {@code comp} (a brotli stream) and returns the
     * decompressed bytes. Byte-identical to the CLI's
     * {@code org.brotli ... BrotliInputStream}. Throws
     * {@link IllegalStateException} if the bridge fails.
     */
    public static byte[] decompress(byte[] comp) {
        final int inPtr = brotliInputReserve(comp.length);
        if (inPtr == 0 && comp.length > 0)
            throw new IllegalStateException("brotli: input reserve failed (" + comp.length + " bytes)");
        bridgeBrotliIn(inPtr, Address.ofData(comp).toInt(), comp.length);
        final int ret = brotliDecode(comp.length);
        if (ret < 0) {
            throw new IllegalStateException("brotli decode failed, code " + ret);
        }
        final byte[] out = new byte[ret];
        bridgeBrotliOut(Address.ofData(out).toInt(), brotliOutputPtr(), ret);
        return out;
    }
}
