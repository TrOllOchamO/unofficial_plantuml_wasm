// PROVENANCE: home-grown module, modeled on JpegBridge / FreetypeBridge.
// Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the
 * Emscripten-compiled zlib 1.3.1 module (OpenJDK 25 sources, zlib-emcc.wasm)
 * after wasm-merge.
 *
 *   - `zlib.*`          -> Emscripten exports of zlib-emcc.wasm
 *   - `bridge.zlib_in`  -> synthetic stub, rewritten by the postprocess
 *                         (build-tools/WatSurgery.java) into `memory.copy mZ 0`
 *                         (plantuml -> zlib)
 *   - `bridge.zlib_out` -> rewritten into `memory.copy 0 mZ` (zlib -> plantuml)
 *
 * WHY: the CLI's `-tpng` deflates the IDAT through
 * java.util.zip.Deflater, which under Temurin OpenJDK 25.0.2 is the BUNDLED
 * NATIVE zlib 1.3.1 (`strings lib/libzip.so` -> "deflate 1.3.1 Copyright
 * 1995-2024"). TeaVM-WASI backs Deflater with JZlib 1.1.3 (an older zlib)
 * whose deflate stream DIVERGES on large streams (proven:
 * sequence-diagram-068 truecolor, 534 KB inflated -> JDK Deflater(7)
 * reproduces the ref IDAT byte-exact (24167 B), JZlib(7) does NOT (24248 B,
 * first diff @ byte 4)). To make the IDAT byte-identical to the CLI we
 * deflate through THIS zlib 1.3.1 with the SAME parameters as the JDK
 * (windowBits 15, memLevel 8, Z_DEFAULT_STRATEGY).
 *
 * mZ (zlib's memory index) is DYNAMIC (PostprocessDriver.java from the
 * merged modules); the @Import being name-based, the runtime is correct
 * whatever mZ. zlib is only merged if feature.format.png is ON AND the
 * TeaVM wasm actually imports the "zlib" module (otherwise ZlibBridge is
 * tree-shaken and 0 zlib-wasm symbols are embedded - PNG OFF gate honored).
 *
 * Protocol: copy the uncompressed bytes into input_buf via bridgeZlibIn,
 * call zlibDeflate(len, level), read back output_buf[0..ret).
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Address;
import org.teavm.interop.Import;

public final class ZlibBridge {

    private ZlibBridge() {}

    /** Ensures the input buffer holds len bytes; returns its address (or 0).
     *  Allocated on demand (zlib keeps no static buffer). */
    @Import(name = "zlib_input_reserve", module = "zlib")
    public static native int zlibInputReserve(int len);

    /** Address of the compressed output (valid after zlib_deflate). */
    @Import(name = "zlib_output_ptr", module = "zlib")
    public static native int zlibOutputPtr();

    /** Deflates input_buf[0..inLen) at the given level (windowBits 15,
     *  memLevel 8, Z_DEFAULT_STRATEGY - exactly java.util.zip.Deflater(level)).
     *  Returns the compressed length in output_buf, or a negative code
     *  (-1 init, -2 buffer too small, -3 no Z_STREAM_END). */
    @Import(name = "zlib_deflate", module = "zlib")
    public static native int zlibDeflate(int inLen, int level);

    /** plantuml (m0) -> zlib (mZ). Rewritten into `memory.copy mZ 0`. */
    @Import(name = "zlib_in", module = "bridge")
    public static native void bridgeZlibIn(int dstMZ, int srcM0, int len);

    /** zlib (mZ) -> plantuml (m0). Rewritten into `memory.copy 0 mZ`. */
    @Import(name = "zlib_out", module = "bridge")
    public static native void bridgeZlibOut(int dstM0, int srcMZ, int len);

    /**
     * Deflates {@code raw} with zlib 1.3.1 at level {@code level}, zlib
     * header (78 xx). Reproduces byte-for-byte the stream of JDK 25's
     * java.util.zip.Deflater(level) (native zlib 1.3.1). Throws
     * {@link IllegalStateException} if the bridge fails.
     */
    public static byte[] deflate(byte[] raw, int level) {
        final int inPtr = zlibInputReserve(raw.length);
        if (inPtr == 0 && raw.length > 0)
            throw new IllegalStateException("zlib: input reserve failed (" + raw.length + " bytes)");
        bridgeZlibIn(inPtr, Address.ofData(raw).toInt(), raw.length);
        final int ret = zlibDeflate(raw.length, level);
        if (ret < 0) {
            throw new IllegalStateException("zlib deflate failed, code " + ret);
        }
        final byte[] out = new byte[ret];
        bridgeZlibOut(Address.ofData(out).toInt(), zlibOutputPtr(), ret);
        return out;
    }
}
