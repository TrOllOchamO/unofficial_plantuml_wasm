// PROVENANCE: our own code (glue), modelled on HbBridge. Category: GLUE.
/*
 * Bridge to the REAL XeTeX measurement module (third-party/xetex/
 * xetex-bridge.wasm, memory mT after wasm-merge): the module IS XeTeX (TeX
 * Live branch2025, cross-compiled emcc, harfbuzz/freetype/icu/teckit
 * in-tree) with the LatexManager preamble baked into an embedded
 * plantuml.fmt and the Latin Modern OpenType text fonts in a pack (brotli data
 * module res_XetexPackData, loaded once into the module). XeTeX is
 * the engine behind the reference `xelatex`: math AND text-inside-formula
 * metrics (\ , \text{}) are byte-identical on the full bench (58 formulas +
 * 18 macro formulas + 20 text formulas).
 *
 *   - `xetex.*`         -> Emscripten exports of xetex-bridge.wasm
 *   - `bridge.tex_in`   -> rewritten by WatSurgery into `memory.copy mT 0`
 *   - `bridge.tex_out`  -> rewritten into `memory.copy 0 mT`
 *
 * Fresh-process model: each measure writes the FULL protocol stream
 * (\begin{document} ... {\sbox0{$f$}\typeout{G0:...}} ... \end{document})
 * into tex_in, calls tex_measure(len), and parses the G-lines from tex_out.
 * web2c TeX is not re-entrant, so the module snapshots its live memory on
 * the first call and restores it before every later one (tex-bridge.c):
 * every call behaves as a brand-new xetex process. The module runs
 * entirely on in-memory buffers (zero WASI at runtime, the merged wasm's
 * wasi imports are dead no-op stubs). Merged only when feature.format.latex
 * is on and the wasm imports "xetex".
 */
package org.plantumlwasm.bridge;

import org.teavm.interop.Address;
import org.teavm.interop.Import;

public final class TexBridge {

    private TexBridge() {}

    @Import(name = "tex_in_buf", module = "xetex")
    static native int texInBuf();

    @Import(name = "tex_in_capacity", module = "xetex")
    static native int texInCapacity();

    @Import(name = "tex_out_buf", module = "xetex")
    static native int texOutBuf();

    @Import(name = "tex_out_len", module = "xetex")
    static native int texOutLen();

    @Import(name = "tex_pack_buf", module = "xetex")
    static native int texPackBuf();

    @Import(name = "tex_pack_capacity", module = "xetex")
    static native int texPackCapacity();

    /** Index the pack written at tex_pack_buf(): file count, or < 0. */
    /** Grow the module memory to its fixed target ONCE, before any buffer
     *  address is read. The bridge is linked growable with a tiny initial, so
     *  a render that never touches LaTeX/math leaves xetex at that initial
     *  instead of committing the whole ~512 MiB arena. Returns pages, or < 0. */
    @Import(name = "tex_reserve", module = "xetex")
    static native int texReserve();

    @Import(name = "tex_pack_load", module = "xetex")
    static native int texPackLoad(int len);

    /** Run XeTeX on tex_in[0..inLen) (protocol stream); terminal output
     *  lands in tex_out. Returns the TeX exit code (0 = success). */
    @Import(name = "tex_measure", module = "xetex")
    static native int texMeasure(int inLen);

    /** plantuml (m0) -> xetex (mT). Rewritten into `memory.copy mT 0`. */
    @Import(name = "tex_in", module = "bridge")
    static native void bridgeTexIn(int dstMT, int srcM0, int len);

    /** xetex (mT) -> plantuml (m0). Rewritten into `memory.copy 0 mT`. */
    @Import(name = "tex_out", module = "bridge")
    static native void bridgeTexOut(int dstM0, int srcMT, int len);

    private static boolean packLoaded;

    /** Load the file pack (formats, fonts) into the module ONCE, before the
     *  first measure: it lives in the top reserve, outside the fresh-process
     *  snapshot. The decompressed copy in our heap is dropped right after. */
    private static void ensurePack() {
        if (packLoaded) return;
        // Grow to the fixed arena BEFORE reading any buffer address (the pack,
        // in/out and snapshot live in the top reserve, placed relative to the
        // full memory size). Idempotent; only reached on the first LaTeX/math.
        if (texReserve() < 0)
            throw new IllegalStateException("xetex: reserve (memory.grow) failed");
        final byte[] pack = org.plantumlwasm.embed.XetexPackData.pack();
        if (pack.length == 0)
            throw new IllegalStateException("xetex: empty pack (feature.format.latex=false?)");
        if (pack.length > texPackCapacity())
            throw new IllegalStateException("xetex: pack " + pack.length
                    + " > capacity " + texPackCapacity());
        bridgeTexIn(texPackBuf(), Address.ofData(pack).toInt(), pack.length);
        final int n = texPackLoad(pack.length);
        if (n <= 0) throw new IllegalStateException("xetex: invalid pack, code " + n);
        packLoaded = true;
    }

    /** Runs the protocol stream and returns the full terminal output. */
    public static byte[] run(byte[] stream) {
        ensurePack();
        if (stream.length > texInCapacity())
            throw new IllegalStateException("protocol stream > tex_in capacity ("
                    + stream.length + " > " + texInCapacity() + ")");
        bridgeTexIn(texInBuf(), Address.ofData(stream).toInt(), stream.length);
        texMeasure(stream.length);
        final int outLen = texOutLen();
        final byte[] out = new byte[outLen];
        if (outLen > 0) bridgeTexOut(Address.ofData(out).toInt(), texOutBuf(), outLen);
        // A non-zero exit (TeX error) is NOT thrown here: the caller replays
        // the reference LatexManager reader on the terminal output and raises
        // the upstream IllegalArgumentException with the byte-identical
        // transcript (crash-diagram parity). An empty terminal is the only
        // impossible state.
        if (outLen == 0)
            throw new IllegalStateException("xetex: empty terminal (rc without output)");
        return out;
    }
}
