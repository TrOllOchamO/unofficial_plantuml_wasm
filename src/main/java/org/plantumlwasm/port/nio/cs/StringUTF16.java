// PROVENANCE: our own code. Category: GLUE (compile satisfier).
//
// The JDK's sun.nio.cs.StringUTF16 (ported namespace org.plantumlwasm.port.nio.cs) reads chars out of a compact String's
// UTF-16 byte array via jdk.internal.misc.Unsafe. It is referenced ONLY by
// the ArrayEncoder byte[]-source fast paths of the ported DoubleByte /
// SingleByte encoders, which are unreachable from the decode-only wasm
// entry points (nothing calls ArrayEncoder there); this plain equivalent
// exists so the verbatim ported sources compile. Layout is the documented
// HotSpot compact-string one (little-endian char units).
package org.plantumlwasm.port.nio.cs;

final class StringUTF16 {

    private StringUTF16() {}

    static char getChar(byte[] val, int index) {
        index <<= 1;
        return (char) ((val[index] & 0xff) | ((val[index + 1] & 0xff) << 8));
    }
}
