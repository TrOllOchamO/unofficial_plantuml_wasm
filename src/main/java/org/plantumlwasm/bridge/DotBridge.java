// PROVENANCE: reused from src/main/java/com/example/DotBridge.java,
// renamed org.plantumlwasm.bridge.DotBridge. Category: GLUE.
/*
 * Bridge between the TeaVM-compiled plantuml module (memory 0) and the
 * Emscripten-compiled graphviz module (memory 2) after wasm-merge.
 *
 *   - `graphviz.*`  -> Emscripten exports of graphviz-emcc.wasm
 *   - `bridge.in`   -> synthetic stub, rewritten by build-tools/WatSurgery.java
 *                     into `memory.copy 2 0` (plantuml -> graphviz)
 *   - `bridge.out`  -> rewritten into `memory.copy 0 2` (graphviz -> plantuml)
 *
 * Memory layout of OUR project (!= reference: it had graphviz=m1):
 *   m0 = plantuml (TeaVM)   m1 = freetype (Emscripten)   m2 = graphviz (Emscripten)
 *
 * Flow from GraphVizjsTeaVMEngine.renderDotToSvg:
 *   1. bridgeIn(dotInputBuf(), &dotBytes[0], dotBytes.length);   // m0 → m2
 *   2. int svgLen = dotRenderBuffered(dotBytes.length);          // layout + render
 *   3. byte[] svg = new byte[svgLen];
 *   4. bridgeOut(&svg[0], dotOutputBuf(), svgLen);               // m2 → m0
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Import;

public final class DotBridge {

    private DotBridge() {}

    @Import(name = "dot_input_buf", module = "graphviz")
    public static native int dotInputBuf();

    @Import(name = "dot_input_capacity", module = "graphviz")
    public static native int dotInputCapacity();

    @Import(name = "dot_output_buf", module = "graphviz")
    public static native int dotOutputBuf();

    @Import(name = "dot_render_buffered", module = "graphviz")
    public static native int dotRenderBuffered(int dotLen);

    /** plantuml (m0) -> graphviz (m2). Rewritten into `memory.copy 2 0`. */
    @Import(name = "in", module = "bridge")
    public static native void bridgeIn(int dstM2, int srcM0, int len);

    /** graphviz (m2) -> plantuml (m0). Rewritten into `memory.copy 0 2`. */
    @Import(name = "out", module = "bridge")
    public static native void bridgeOut(int dstM0, int srcM2, int len);
}
