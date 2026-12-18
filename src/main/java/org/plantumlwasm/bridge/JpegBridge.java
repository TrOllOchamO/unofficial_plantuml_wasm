// PROVENANCE: reused from src/main/java/com/example/JpegBridge.java,
// renamed org.plantumlwasm.bridge.JpegBridge. Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the
 * Emscripten-compiled libjpeg module (OpenJDK libjavajpeg tree) after
 * wasm-merge. Modeled on FreetypeBridge and DotBridge:
 *
 *   - `libjpeg.*`        -> Emscripten exports of libjpeg-emcc.wasm
 *   - `bridge.jpeg_in`   -> synthetic stub, rewritten by the postprocess
 *                          (build-tools/WatSurgery.java) into
 *                          `memory.copy mJ 0` (plantuml -> libjpeg)
 *   - `bridge.jpeg_out`  -> rewritten into `memory.copy 0 mJ` (libjpeg -> plantuml)
 *
 * libjpeg's memory index mJ is DYNAMIC (assigned by PostprocessDriver.java
 * from the modules actually merged). The postprocess receives it via --mems;
 * the @Import below are name-based, so the runtime is correct whatever mJ.
 *
 * Why: upstream's AtomImg loads any format Java's ImageIO supports -
 * JPEG/PNG/GIF/BMP. Our SImageIO.read shadow handles JPEG via libjpeg;
 * host-provided PNG goes through VERBATIM via
 * EmbeddedDataUrlImage (no decoder). N.B.: libjpeg is only merged if
 * feature.embed.images is ON AND the TeaVM wasm actually imports the
 * "libjpeg" module (otherwise JpegBridge is tree-shaken).
 *
 * Decode protocol: the caller copies the JPEG bytes into input_buf via
 * bridgeJpegIn, calls jpegDecode(len), then reads back output_buf: 8-byte
 * header (width, height) + width*height*4 RGBA pixels.
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Import;

public final class JpegBridge {

    private JpegBridge() {}

    /** Ensures the JPEG scratch buffer holds len bytes; returns its address.
     *  Allocated on demand (no static 8 MB buffer). */
    @Import(name = "jpeg_input_reserve", module = "libjpeg")
    public static native int jpegInputReserve(int len);

    /** Address of the packed [w][h][RGBA] output (valid after jpeg_decode). */
    @Import(name = "jpeg_output_ptr", module = "libjpeg")
    public static native int jpegOutputPtr();

    /** Decodes a JPEG in input_buf [0..inLen). Returns the size of the packed
     *  payload (header + pixels) in output_buf, or a negative error code
     *  (-1 = invalid JPEG, -2 = output buffer too small). */
    @Import(name = "jpeg_decode", module = "libjpeg")
    public static native int jpegDecode(int inLen);

    /** plantuml (m0) -> libjpeg (m3). Rewritten into `memory.copy 3 0`. */
    @Import(name = "jpeg_in", module = "bridge")
    public static native void bridgeJpegIn(int dstM3, int srcM0, int len);

    /** libjpeg (m3) -> plantuml (m0). Rewritten into `memory.copy 0 3`. */
    @Import(name = "jpeg_out", module = "bridge")
    public static native void bridgeJpegOut(int dstM0, int srcM3, int len);
}
