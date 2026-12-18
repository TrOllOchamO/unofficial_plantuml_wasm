// PROVENANCE: reimplementation of the JDK's PNG writer (javax.imageio,
// com.sun.imageio.plugins.png.PNGImageWriter and RowFilter) for the PNG
// output, byte-identical to the CLI's; net.sourceforge.plantuml.png.PngIO
// (overlay) chooses the color type and the metadata.
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/com/sun/imageio/plugins/png/PNGImageWriter.java sha256: [nodiff: reimplementation]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/com/sun/imageio/plugins/png/RowFilter.java sha256: [nodiff: reimplementation]
// Category: PORT (JDK).
/*
 * Copyright (c) 2000, 2024, Oracle and/or its affiliates. All rights reserved.
 * Modifications Copyright (c) 2025, 2026, the plantuml-wasm contributors.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
package org.plantumlwasm.raster;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

public final class PngWriter {

    // PNGImageWriter passes deflaterLevel = 9 - round(9 * levelToQuality(7)):
    // levelToQuality(7) = 1 - (7-1)/8 = 0.25, round(9*0.25) = 2, hence 7.
    private static final int DEFLATER_LEVEL_IDAT = 7;

    private PngWriter() {
    }

    /** IDAT of color type 3: adaptive filters (RowFilter, palette), deflate level 7. */
    public static byte[] encodePaletteIdat(byte[] indices, int width, int height)
            throws IOException {
        final int bpp = 1;
        final int bpr = width; // bytes per row (8 bits/sample, 1 band)
        final byte[] curr = new byte[bpr + bpp];
        final byte[] prev = new byte[bpr + bpp];
        final byte[][] f = new byte[5][bpr + bpp];

        // Uncompressed stream: per scanline, [filterType][bpr filtered bytes].
        // Accumulated whole, then deflated via the wasm zlib (the JDK's own, 1.3.2)
        // (java.util.zip.Deflater under TeaVM = JZlib 1.1.3, whose stream
        // DIVERGES from the JDK's native zlib; ZlibBridge.deflate matches the JDK).
        final byte[] raw = new byte[height * (1 + bpr)];
        int q = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < bpr; x++)
                curr[bpp + x] = indices[y * width + x];

            final int filterType = filterRowPalette(curr, prev, f, bpr, bpp);
            raw[q++] = (byte) filterType;
            System.arraycopy(f[filterType], bpp, raw, q, bpr);
            q += bpr;

            // swap curr/prev
            for (int i = 0; i < curr.length; i++)
                prev[i] = curr[i];
        }
        return deflateIdat(raw);
    }

    /** Deflates the raw IDAT stream at DEFLATER_LEVEL_IDAT via the
     *  wasm zlib (the JDK's own, 1.3.2), byte-identical to the CLI. */
    private static byte[] deflateIdat(byte[] raw) {
        return org.plantumlwasm.bridge.ZlibBridge.deflate(raw, DEFLATER_LEVEL_IDAT);
    }

    /** IDAT of truecolor (RGB or RGBA): filter None on every row (RowFilter, non-palette). */
    public static byte[] encodeRgbIdat(int[] px, int width, int height, boolean alpha)
            throws IOException {
        final int bpp = alpha ? 4 : 3;
        final byte[] raw = new byte[height * (1 + width * bpp)];
        int q = 0;
        for (int y = 0; y < height; y++) {
            raw[q++] = 0; // filter None
            for (int x = 0; x < width; x++) {
                final int argb = px[y * width + x];
                raw[q++] = (byte) ((argb >>> 16) & 0xFF);
                raw[q++] = (byte) ((argb >>> 8) & 0xFF);
                raw[q++] = (byte) (argb & 0xFF);
                if (alpha)
                    raw[q++] = (byte) ((argb >>> 24) & 0xFF);
            }
        }
        return deflateIdat(raw);
    }

    /**
     * Reproduction of com.sun.imageio.plugins.png.RowFilter.filterRow for a
     * PALETTE image. Returns the chosen filter type (0..4) and writes the
     * filtered line into scratch[type]. OpenJDK MSE heuristic: None=sum of
     * bytes, Sub/Up/Average/Paeth=sum of |signed filtered bytes|; first
     * strict minimum (a tie keeps the lowest-index filter).
     */
    private static int filterRowPalette(byte[] curr, byte[] prev, byte[][] scratch,
            int bytesPerRow, int bpp) {
        final int end = bytesPerRow + bpp;

        // None (0): badness = sum of the bytes (all >= 0 unsigned)
        int b0 = 0;
        for (int i = bpp; i < end; i++)
            b0 += curr[i] & 0xff;

        // Sub (1) - NB: badness = sum of abs(INTEGER difference), not of the
        // signed filtered byte (RowFilter.subFilter: difference = curr - left
        // on ints 0..255 => -255..255, badness += abs(difference)). Only the
        // STORED value is (byte)difference.
        final byte[] sub = scratch[1];
        int b1 = 0;
        for (int i = bpp; i < end; i++) {
            final int d = (curr[i] & 0xff) - (curr[i - bpp] & 0xff);
            sub[i] = (byte) d;
            b1 += abs(d);
        }

        // Up (2)
        final byte[] up = scratch[2];
        int b2 = 0;
        for (int i = bpp; i < end; i++) {
            final int d = (curr[i] & 0xff) - (prev[i] & 0xff);
            up[i] = (byte) d;
            b2 += abs(d);
        }

        // Average (3)
        final byte[] avg = scratch[3];
        int b3 = 0;
        for (int i = bpp; i < end; i++) {
            final int d = (curr[i] & 0xff) - (((curr[i - bpp] & 0xff) + (prev[i] & 0xff)) / 2);
            avg[i] = (byte) d;
            b3 += abs(d);
        }

        // Paeth (4)
        final byte[] pae = scratch[4];
        int b4 = 0;
        for (int i = bpp; i < end; i++) {
            final int d = (curr[i] & 0xff)
                    - paeth(curr[i - bpp] & 0xff, prev[i] & 0xff, prev[i - bpp] & 0xff);
            pae[i] = (byte) d;
            b4 += abs(d);
        }

        int minBadness = b0;
        int filterType = 0;
        if (b1 < minBadness) { minBadness = b1; filterType = 1; }
        if (b2 < minBadness) { minBadness = b2; filterType = 2; }
        if (b3 < minBadness) { minBadness = b3; filterType = 3; }
        if (b4 < minBadness) { minBadness = b4; filterType = 4; }

        if (filterType == 0)
            System.arraycopy(curr, bpp, scratch[0], bpp, bytesPerRow);
        return filterType;
    }

    private static int abs(int v) {
        return v < 0 ? -v : v;
    }

    private static int paeth(int a, int b, int c) {
        final int p = a + b - c;
        final int pa = p >= a ? p - a : a - p;
        final int pb = p >= b ? p - b : b - p;
        final int pc = p >= c ? p - c : c - p;
        if (pa <= pb && pa <= pc)
            return a;
        if (pb <= pc)
            return b;
        return c;
    }

    /** Writes the deflate stream as IDAT chunks of at most 32768 bytes
     *  (PNGImageWriter's IDATOutputStream, chunkLength=32768). */
    public static void writeIdat(OutputStream os, byte[] compressed) throws IOException {
        final int chunkLength = 32768;
        int off = 0;
        if (compressed.length == 0) {
            writeChunk(os, "IDAT", new byte[0]);
            return;
        }
        while (off < compressed.length) {
            final int len = Math.min(chunkLength, compressed.length - off);
            final byte[] part = new byte[len];
            System.arraycopy(compressed, off, part, 0, len);
            writeChunk(os, "IDAT", part);
            off += len;
        }
    }

    public static void writeIhdr(OutputStream os, int width, int height, int colorType)
            throws IOException {
        final byte[] ihdr = new byte[13];
        writeU32BE(ihdr, 0, width);
        writeU32BE(ihdr, 4, height);
        ihdr[8] = 8;                 // bit depth
        ihdr[9] = (byte) colorType;  // color type
        ihdr[10] = 0;                // compression
        ihdr[11] = 0;                // filter method
        ihdr[12] = 0;                // interlace
        writeChunk(os, "IHDR", ihdr);
    }

    /** pHYs (if dpi != 96), tEXt(copyleft), iTXt(compressed plantuml). Exact
     *  PNGImageWriter order: pHYs before tEXt/iTXt; tEXt before iTXt. */
    public static byte[] textKeyword(String keyword, String value) {
        final byte[] k = keyword.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        final byte[] v = value.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        final byte[] out = new byte[k.length + 1 + v.length];
        System.arraycopy(k, 0, out, 0, k.length);
        out[k.length] = 0;
        System.arraycopy(v, 0, out, k.length + 1, v.length);
        return out;
    }

    /**
     * Compressed iTXt, reproducing PNGImageWriter.write_iTXt + deflate():
     * keyword \0 compFlag(1) compMethod(0) langTag(empty) \0 transKeyword(empty) \0
     * + DeflaterOutputStream(UTF-8 text) [default zlib level 6 => 78 9c].
     */
    public static byte[] itxtCompressed(String keyword, String text) throws IOException {
        final byte[] k = keyword.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        final byte[] t = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        // Default DeflaterOutputStream = Deflater(DEFAULT_COMPRESSION) => zlib
        // level 6 (header 78 9c). We deflate via the wasm zlib (the JDK's own, 1.3.2)
        // for JDK byte-exactness, like the IDAT. Level 6 = zlib
        // Z_DEFAULT_COMPRESSION (-1).
        final byte[] compressed =
                org.plantumlwasm.bridge.ZlibBridge.deflate(t, 6);

        final ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(k, 0, k.length);
        b.write(0);
        b.write(1); // compression flag
        b.write(0); // compression method
        b.write(0); // empty language tag + terminator
        b.write(0); // empty translated keyword + terminator
        b.write(compressed, 0, compressed.length);
        return b.toByteArray();
    }

    public static void writeU32BE(byte[] buf, int pos, int v) {
        buf[pos]     = (byte) ((v >>> 24) & 0xFF);
        buf[pos + 1] = (byte) ((v >>> 16) & 0xFF);
        buf[pos + 2] = (byte) ((v >>> 8) & 0xFF);
        buf[pos + 3] = (byte) (v & 0xFF);
    }

    public static void writeChunk(OutputStream out, String type, byte[] body) throws IOException {
        final byte[] len = new byte[4];
        writeU32BE(len, 0, body.length);
        out.write(len);
        final byte[] typeBytes = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.write(typeBytes);
        out.write(body);
        final java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(typeBytes);
        crc.update(body);
        final byte[] crcBytes = new byte[4];
        writeU32BE(crcBytes, 0, (int) crc.getValue());
        out.write(crcBytes);
    }
}
