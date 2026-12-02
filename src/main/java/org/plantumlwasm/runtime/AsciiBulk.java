// PROVENANCE: our own code. Category: GLUE (runtime).
//
// Replacement for the two jdk.internal.access.JavaLangAccess intrinsics the
// ported sun.nio.cs decoders use as ASCII fast paths (see the origin patch
// in patches/upstream/openjdk-jdk25u-jdk-25.0.2-ga): uncheckedDecodeASCII /
// uncheckedEncodeASCII copy ASCII units until the first non-ASCII one and
// return the count. Plain loops with the same documented contract; the
// surrounding IJG-style per-unit loops handle everything past the returned
// count, so behavior is identical with or without the fast path.
//
// WINDOWS pins the ported JISAutoDetect OS branch to the reference CLI's
// platform (Linux container): getSJISName() == "Shift_JIS".
package org.plantumlwasm.runtime;

public final class AsciiBulk {

    private AsciiBulk() {}

    public static final boolean WINDOWS = false;

    /** Copies ASCII bytes to chars, stops at the first non-ASCII byte. */
    public static int decodeAscii(byte[] src, int sp, char[] dst, int dp, int len) {
        int n = 0;
        while (n < len && src[sp + n] >= 0) {
            dst[dp + n] = (char) src[sp + n];
            n++;
        }
        return n;
    }

    /** Copies ASCII chars to bytes, stops at the first non-ASCII char. */
    public static int encodeAscii(char[] src, int sp, byte[] dst, int dp, int len) {
        int n = 0;
        while (n < len && src[sp + n] < 0x80) {
            dst[dp + n] = (byte) src[sp + n];
            n++;
        }
        return n;
    }
}
