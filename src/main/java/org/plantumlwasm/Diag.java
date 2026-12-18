// PROVENANCE: home-grown debug tool (log buffer emitted with the result). Category: GLUE (debug).
// The standalone wasm has NO WASI => System.err is a no-op. Here we
// accumulate diagnostic lines in a buffer and WasmEntry PREFIXES them to the
// result bytes (between =DIAG= / =ENDDIAG= markers), readable by reading the
// raw output file (the PNG decoder ignores a prefix anyway). Debug only:
// call nothing in a normal build.
package org.plantumlwasm;

public final class Diag {
    private static final StringBuilder BUF = new StringBuilder();
    private Diag() {}

    public static void log(String s) { BUF.append(s).append('\n'); }

    /** Returns the framed buffer and clears it, or null if empty. */
    public static byte[] drain() {
        if (BUF.length() == 0) return null;
        byte[] b = ("=DIAG=\n" + BUF + "=ENDDIAG=\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        BUF.setLength(0);
        return b;
    }
}
