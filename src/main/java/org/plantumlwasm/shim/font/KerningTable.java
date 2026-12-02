// PROVENANCE: home-grown code (home-grown port, TTF 'kern' table parser). Category: GLUE.
/*
 * Parser for the TrueType 'kern' table.
 *
 * sfntly 1.0.1 doesn't expose a KerningTable class (only the Tag constant),
 * so we go straight at the raw TTF bytes and read the subtables ourselves.
 * Supports format-0 subtables (the only widely deployed one - DejaVu Sans
 * ships exactly that). GPOS-based kerning (OpenType) is NOT parsed.
 */
package org.plantumlwasm.shim.font;

public final class KerningTable {

    private final int[] keys;   // sorted ascending, packed (left<<16|right)
    private final short[] values;

    private KerningTable(int[] keys, short[] values) {
        this.keys = keys;
        this.values = values;
    }

    /** Kerning adjustment in font units for the (leftGlyph, rightGlyph) pair, or 0. */
    public int get(int leftGlyph, int rightGlyph) {
        if (keys.length == 0) return 0;
        int key = (leftGlyph << 16) | (rightGlyph & 0xFFFF);
        int lo = 0, hi = keys.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int k = keys[mid];
            if (k == key) return values[mid];
            if (k < key) lo = mid + 1;
            else hi = mid - 1;
        }
        return 0;
    }

    /** Parse a TrueType/OpenType 'kern' table from the raw file bytes. */
    public static KerningTable parse(byte[] ttf) {
        try {
            int tableOffset = findTable(ttf, 0x6b65726e); // 'kern'
            if (tableOffset < 0) return empty();

            int p = tableOffset;
            int version = u16(ttf, p); p += 2;
            int nTables;
            if (version == 0) {
                nTables = u16(ttf, p); p += 2;
            } else if (version == 1) {
                p = tableOffset + 4;
                nTables = (int) (u32(ttf, p) & 0xFFFFFFFFL);
                p += 4;
            } else {
                return empty();
            }

            int[] keyBuf = new int[0];
            short[] valBuf = new short[0];

            for (int t = 0; t < nTables; t++) {
                int subStart = p;
                u16(ttf, p); p += 2; // subVersion
                int subLength = u16(ttf, p); p += 2;
                int coverage = u16(ttf, p); p += 2;
                int format = (coverage >> 8) & 0xFF;
                boolean horizontal = (coverage & 0x1) != 0;
                if (!horizontal || format != 0) {
                    p = subStart + subLength;
                    continue;
                }
                int nPairs = u16(ttf, p); p += 2;
                p += 6; // searchRange + entrySelector + rangeShift
                int start = keyBuf.length;
                keyBuf = grow(keyBuf, start + nPairs);
                valBuf = grow(valBuf, start + nPairs);
                for (int i = 0; i < nPairs; i++) {
                    int left = u16(ttf, p); p += 2;
                    int right = u16(ttf, p); p += 2;
                    int value = s16(ttf, p); p += 2;
                    keyBuf[start + i] = (left << 16) | (right & 0xFFFF);
                    valBuf[start + i] = (short) value;
                }
                p = subStart + subLength;
            }
            if (keyBuf.length == 0) return empty();
            sortByKey(keyBuf, valBuf);
            return new KerningTable(keyBuf, valBuf);
        } catch (RuntimeException e) {
            return empty();
        }
    }

    public int size() { return keys.length; }

    private static KerningTable empty() {
        return new KerningTable(new int[0], new short[0]);
    }

    private static int findTable(byte[] data, int tag) {
        int numTables = u16(data, 4);
        for (int i = 0; i < numTables; i++) {
            int rec = 12 + i * 16;
            long t = u32(data, rec);
            if ((int) t == tag) {
                return (int) u32(data, rec + 8);
            }
        }
        return -1;
    }

    private static int u16(byte[] d, int off) {
        return ((d[off] & 0xFF) << 8) | (d[off + 1] & 0xFF);
    }

    private static int s16(byte[] d, int off) {
        int v = u16(d, off);
        return (v & 0x8000) != 0 ? v - 0x10000 : v;
    }

    private static long u32(byte[] d, int off) {
        return ((long) (d[off] & 0xFF) << 24)
                | ((long) (d[off + 1] & 0xFF) << 16)
                | ((long) (d[off + 2] & 0xFF) << 8)
                | ((long) (d[off + 3] & 0xFF));
    }

    private static int[] grow(int[] src, int newLen) {
        int[] dst = new int[newLen];
        System.arraycopy(src, 0, dst, 0, src.length);
        return dst;
    }

    private static short[] grow(short[] src, int newLen) {
        short[] dst = new short[newLen];
        System.arraycopy(src, 0, dst, 0, src.length);
        return dst;
    }

    private static void sortByKey(int[] keys, short[] vals) {
        for (int i = 1; i < keys.length; i++) {
            int k = keys[i];
            short v = vals[i];
            int j = i - 1;
            while (j >= 0 && keys[j] > k) {
                keys[j + 1] = keys[j];
                vals[j + 1] = vals[j];
                j--;
            }
            keys[j + 1] = k;
            vals[j + 1] = v;
        }
    }
}
