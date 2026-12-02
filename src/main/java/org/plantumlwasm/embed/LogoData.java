// PROVENANCE: GLUE (embedded data). Bytes of the PlantUML logo as the CLI
// RE-ENCODES it in error SVGs (indexed PNG 80x71, 2316 B), served to our
// eggs/PSystemWelcome overlay for the "Welcome to PlantUML!" screen.
//
// The bytes live RAW in LogoData.res.bin (assembled into a data-only wasm
// module at postprocess, res_LogoData bridge -> memory.copy), NOT as a base64 String
// (which TeaVM would store as UTF-16, x2.66). PNG already compressed => no brotli.
package org.plantumlwasm.embed;

import org.teavm.interop.Address;
import org.teavm.interop.Import;

public final class LogoData {
    private LogoData() {}

    private static final int LEN = 2316;
    private static byte[] CACHE;

    /** resources (mRES) -> plantuml (m0). Rewritten by WatSurgery into
     *  memory.copy 0 mRES: copies LEN bytes from the resources module to dst. */
    @Import(name = "res_LogoData", module = "bridge")
    private static native void resOut(int dst, int srcOffset, int len);

    /** Raw bytes of the logo PNG (byte-identical to those the CLI emits). */
    public static byte[] bytes() {
        if (CACHE == null) {
            byte[] b = new byte[LEN];
            resOut(Address.ofData(b).toInt(), 0, LEN);
            CACHE = b;
        }
        return CACHE;
    }
}
