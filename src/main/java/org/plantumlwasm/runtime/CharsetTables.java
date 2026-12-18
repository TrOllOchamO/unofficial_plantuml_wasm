// PROVENANCE: our own code. Category: GLUE (runtime).
//
// Decoder over the generated charset tables (org.plantumlwasm.embed
// .CharsetData, emitted by build-tools/CharsetTablesGenerator.java from the
// BUILD JDK's own decoders: parity by construction). Serves `-charset`
// values the TeaVM classlib does not implement; WasmEntry tries
// Charset.forName first (US-ASCII, ISO-8859-1, UTF-8, UTF-16* live there).
//
// Table model (see the generator for the writer side):
//  - SINGLE-BYTE: 256-entry char table (0xFFFD unmapped) + multi-char
//    exceptions.
//  - MULTI-BYTE: per length class, per-position byte intervals define a
//    mixed-radix RANK (position significance order stored as a
//    permutation); sorted (rank, count, cp) runs map rank -> codepoint.
//    Length classes are tried shortest-first (structure is prefix-free:
//    at most one class matches). Multi-char mappings are exceptions.
//  - Malformed/unmapped input yields U+FFFD and advances one byte (the
//    String(byte[], Charset) REPLACE behavior; replacement granularity on
//    malformed multi-byte tails is a documented approximation).
package org.plantumlwasm.runtime;

public final class CharsetTables {

    private CharsetTables() {}

    private static final class Single {
        char[] table;
        String[] exc;             // by byte, null when none
    }

    private static final class Cls {
        int len;
        int[] perm;               // significance order (positions)
        int[] radix;              // per position
        int[][] off;              // [position][byte] -> offset, -1 invalid
        int[] runRank, runCount, runCp;
    }

    private static final class Multi {
        Cls[] classes;            // ascending length
        long[] excKey;            // sorted (len,bytes) keys
        String[] excStr;
    }

    private static int cachedCs = -1;
    private static Object cachedTable;

    /** Decodes SRC as charset NAME (any JDK name or alias, case-insensitive).
     *  Returns null when the name is unknown to the tables or the charset is
     *  excluded; unsupportedReason(name) then words the refusal. */
    public static synchronized String decode(byte[] src, String name) {
        final int cs = charsetIndex(name);
        if (cs < 0) return null;
        final int kind = org.plantumlwasm.embed.CharsetData.kindOf(cs);
        if (kind != 0 && kind != 1) return null;
        if (cs != cachedCs) {
            cachedTable = parse(org.plantumlwasm.embed.CharsetData.body(cs), kind);
            cachedCs = cs;
        }
        return kind == 0 ? decodeSingle(src, (Single) cachedTable)
                         : decodeMulti(src, (Multi) cachedTable);
    }

    /** Refusal message for NAME, or null when the tables can decode it. */
    public static String unsupportedReason(String name) {
        final int cs = charsetIndex(name);
        if (cs < 0) return "unsupported charset: " + name;
        final String canon = org.plantumlwasm.embed.CharsetData.canonical(cs);
        switch (org.plantumlwasm.embed.CharsetData.kindOf(cs)) {
            case 2: return "unsupported charset: " + canon
                    + " (stateful encoding, not decodable by table)";
            case 3: return "unsupported charset: " + canon
                    + " (excluded from the embedded tables)";
            case -1: return "unsupported charset: " + name
                    + " (charset tables not embedded in this build)";
            default: return null;
        }
    }

    private static int charsetIndex(String name) {
        final int ni = org.plantumlwasm.embed.CharsetData.nameIndex(name.toLowerCase());
        return ni < 0 ? -1 : org.plantumlwasm.embed.CharsetData.charsetOf(ni);
    }

    // ---- blob parsing (format written by CharsetTablesGenerator) ----
    private static Object parse(byte[] body, int kind) {
        try {
            final java.io.DataInputStream in = new java.io.DataInputStream(
                    new java.io.ByteArrayInputStream(body));
            final int k = in.readUnsignedByte();
            if (k != kind) throw new IllegalStateException("kind mismatch");
            return kind == 0 ? parseSingle(in) : parseMulti(in);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("corrupt charset table", e);
        }
    }

    private static Single parseSingle(java.io.DataInputStream in) throws java.io.IOException {
        final Single s = new Single();
        s.table = new char[256];
        for (int b = 0; b < 256; b++) s.table[b] = in.readChar();
        final int ne = in.readUnsignedShort();
        if (ne > 0) s.exc = new String[256];
        for (int e = 0; e < ne; e++) {
            final int b = in.readUnsignedByte();
            final int n = in.readUnsignedByte();
            final char[] c = new char[n];
            for (int i = 0; i < n; i++) c[i] = in.readChar();
            s.exc[b] = new String(c);
        }
        return s;
    }

    private static Multi parseMulti(java.io.DataInputStream in) throws java.io.IOException {
        final Multi m = new Multi();
        final int nc = in.readUnsignedByte();
        m.classes = new Cls[nc];
        for (int ci = 0; ci < nc; ci++) {
            final Cls c = new Cls();
            c.len = in.readUnsignedByte();
            c.perm = new int[c.len];
            for (int k = 0; k < c.len; k++) c.perm[k] = in.readUnsignedByte();
            c.radix = new int[c.len];
            c.off = new int[c.len][256];
            for (int p = 0; p < c.len; p++) {
                java.util.Arrays.fill(c.off[p], -1);
                final int ni = in.readUnsignedByte();
                int off = 0;
                for (int i = 0; i < ni; i++) {
                    final int lo = in.readUnsignedByte(), hi = in.readUnsignedByte();
                    for (int b = lo; b <= hi; b++) c.off[p][b] = off++;
                }
                c.radix[p] = off;
            }
            final int nr = in.readInt();
            c.runRank = new int[nr]; c.runCount = new int[nr]; c.runCp = new int[nr];
            for (int r = 0; r < nr; r++) {
                c.runRank[r] = in.readInt();
                c.runCount[r] = in.readInt();
                c.runCp[r] = in.readInt();
            }
            m.classes[ci] = c;
        }
        final int ne = in.readUnsignedShort();
        m.excKey = new long[ne];
        m.excStr = new String[ne];
        for (int e = 0; e < ne; e++) {
            final int len = in.readUnsignedByte();
            long key = len;
            for (int i = 0; i < len; i++) key = (key << 8) | in.readUnsignedByte();
            final int n = in.readUnsignedByte();
            final char[] c = new char[n];
            for (int i = 0; i < n; i++) c[i] = in.readChar();
            m.excKey[e] = key;
            m.excStr[e] = new String(c);
        }
        // keys were written in per-class sequence order: sort for search
        for (int i = 1; i < ne; i++)
            for (int j = i; j > 0 && m.excKey[j - 1] > m.excKey[j]; j--) {
                final long tk = m.excKey[j]; m.excKey[j] = m.excKey[j - 1]; m.excKey[j - 1] = tk;
                final String ts = m.excStr[j]; m.excStr[j] = m.excStr[j - 1]; m.excStr[j - 1] = ts;
            }
        return m;
    }

    // ---- decoding ----
    private static String decodeSingle(byte[] src, Single s) {
        final StringBuilder sb = new StringBuilder(src.length);
        for (final byte value : src) {
            final int b = value & 0xff;
            if (s.exc != null && s.exc[b] != null) sb.append(s.exc[b]);
            else sb.append(s.table[b]);
        }
        return sb.toString();
    }

    private static String decodeMulti(byte[] src, Multi m) {
        final StringBuilder sb = new StringBuilder(src.length);
        final int n = src.length;
        int i = 0;
        outer:
        while (i < n) {
            for (final Cls c : m.classes) {
                if (i + c.len > n) continue;
                long rank = 0;
                boolean ok = true;
                for (int k = 0; k < c.len && ok; k++) {
                    final int p = c.perm[k];
                    final int o = c.off[p][src[i + p] & 0xff];
                    if (o < 0) ok = false;
                    else rank = rank * c.radix[p] + o;
                }
                if (!ok) continue;
                final int r = findRun(c, rank);
                if (r >= 0) {
                    sb.appendCodePoint(c.runCp[r] + (int) (rank - c.runRank[r]));
                    i += c.len;
                    continue outer;
                }
                long key = c.len;
                for (int k = 0; k < c.len; k++) key = (key << 8) | (src[i + k] & 0xff);
                final int e = java.util.Arrays.binarySearch(m.excKey, key);
                if (e >= 0) {
                    sb.append(m.excStr[e]);
                    i += c.len;
                    continue outer;
                }
            }
            sb.append((char) 0xFFFD);
            i++;
        }
        return sb.toString();
    }

    private static int findRun(Cls c, long rank) {
        int lo = 0, hi = c.runRank.length - 1, found = -1;
        while (lo <= hi) {
            final int mid = (lo + hi) >>> 1;
            if (c.runRank[mid] <= rank) { found = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        if (found < 0) return -1;
        return rank < (long) c.runRank[found] + c.runCount[found] ? found : -1;
    }
}
