// PROVENANCE: PORT (pure Java) of Java2D's NATIVE C analytic fast-path
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/MaskFill.c sha256:54c04992b95db092 [nodiff: C-to-Java transposition]
// `sun.java2d.loops.MaskFill.FillAAPgram` / `DrawAAPgram` (OpenJDK 25,
// jdk-25.0.5-ga, src/java.desktop/share/native/libawt/java2d/loops/MaskFill.c +
// ParallelogramUtils.h). This is the path SunGraphics2D takes (via
// AAColorViaPgram = PixelToParallelogramConverter[outrenderer=AlphaColorPipe->
// MaskFill.FillAAPgram]) when AA is ON and g.fill(Rectangle2D) /
// g.draw(Rectangle2D) is called - exactly the DriverRectangleG2d case
// (PlantUML boxes).
//
// This fast-path is ANALYTIC (exact coverage by trapezoidal area), DISTINCT
// from the Marlin rasterizer (8x sub-pixel): 1 LSB apart on box edges.
// Reproduced here BYTE-FOR-BYTE in
// deterministic Java.
//
// Key arithmetic reproduced verbatim:
//   - DblToMask(v) = (byte)(v*255.9999)
//   - DblToLong(d) = (long)(d * (1L<<32)); LongOneHalf = 1L<<31
//   - SORT_PGRAM / PGRAM_MIN_MAX / PGRAM_INIT_X (ParallelogramUtils.h)
//   - storeEdge/ACCUM_EDGE/INSERT_ACCUM (float trapezoidal accumulation)
//
// The native `maskfill` function (which blends the coverage into the pixels)
// is replaced here by writing the 0..255 COVERAGE into a byte[W*H] mask
// (absolute coords); the byte-exact MaskFill blit is done by
// RasterGraphics2D (as for the Marlin Renderer). The clip = full frame
// [0,0,W,H] intersected with the bbox (PlantUML's rectangular clip is
// applied at the blit, parity with MarlinRasterizer).
//
// Category: PORT. See docs/formats.md (PNG), patches/MANIFEST.md.
/*
 * Copyright (c) 2000, 2013, Oracle and/or its affiliates. All rights reserved.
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
package org.plantumlwasm.shim.sun_java2d.marlin;

public final class PgramAA {

    private static final int MASK_BUF_LEN = 1024;
    private static final double MIN_DELTA = 1.0 / 256.0;
    private static final long LONG_ONE_HALF = 1L << 31;

    // (byte)(v*255.9999) - C promotion to unsigned char = truncation to the
    // low 8 bits of a cast to int (C cast double->unsigned char = trunc
    // toward 0 then &0xff).
    private static int dblToMask(double v) {
        return ((int) (v * 255.9999)) & 0xff;
    }

    private static long dblToLong(double d) {
        // (long)(d * (1L<<32)) - exact double multiplication then truncating cast.
        return (long) (d * 9.223372036854776E18 / 2147483648.0); // = d * 2^32
    }

    // --- output context: coverage mask + absolute bbox ---
    private final byte[] mask;
    private final int W, H;
    private int bx0, by0, bx1, by1; // touched bbox (x1/y1 exclusive)

    private PgramAA(byte[] mask, int W, int H) {
        this.mask = mask; this.W = W; this.H = H;
        this.bx0 = Integer.MAX_VALUE; this.by0 = Integer.MAX_VALUE;
        this.bx1 = Integer.MIN_VALUE; this.by1 = Integer.MIN_VALUE;
    }

    // current clip bounds (full frame intersected with the shape bbox), set by fill/draw.
    private int cx1, cy1, cx2, cy2;

    /**
     * Replaces `(*pPrim->funcs.maskfill)(pRow, pMask, ..., w, h, ...)`:
     * writes the coverage into the mask for w x h pixels starting at
     * ABSOLUTE (px,py). pMaskArr==null => full 0xFF coverage (solid center).
     * maskscan: the native semantics is followed here - maskscan==0 => the
     * same value reused per row (fractional column/row cases); otherwise one
     * value per column.
     */
    private void emit(int px, int py, byte[] pMaskArr, int moffStart, int maskscan,
                      int w, int h) {
        for (int j = 0; j < h; j++) {
            final int y = py + j;
            if (y < 0 || y >= H) continue;
            final int rowBase = y * W;
            for (int i = 0; i < w; i++) {
                final int x = px + i;
                if (x < 0 || x >= W) continue;
                final int cov;
                if (pMaskArr == null) cov = 0xff;
                else if (maskscan == 0) cov = pMaskArr[moffStart] & 0xff;
                else cov = pMaskArr[moffStart + j * maskscan + i] & 0xff;
                if (cov == 0) continue;
                mask[rowBase + x] = (byte) cov;
                if (x < bx0) bx0 = x; if (x + 1 > bx1) bx1 = x + 1;
                if (y < by0) by0 = y; if (y + 1 > by1) by1 = y + 1;
            }
        }
    }

    // ============================ fillAARect ============================
    private void fillAARect(double x1, double y1, double x2, double y2) {
        int rx1 = (int) Math.ceil(x1);
        int ry1 = (int) Math.ceil(y1);
        int rx2 = (int) Math.floor(x2);
        int ry2 = (int) Math.floor(y2);
        final int width = cx2 - cx1;
        // edge coverage fractions
        x1 = rx1 - x1;
        y1 = ry1 - y1;
        x2 = x2 - rx2;
        y2 = y2 - ry2;
        if (ry2 < ry1) {
            y1 = y1 + y2 - 1.0;
            ry2 = cy2;
        }
        if (rx2 < rx1) {
            x1 = x1 + x2 - 1.0;
            rx2 = cx2;
        }
        // row mask buffer (per-column coverage, indexed from cx1)
        final byte[] pMask = new byte[Math.max(width, 1)];
        int cyy = cy1;
        // "top fractional row"
        if (cyy < ry1) {
            final byte midcov = (byte) dblToMask(y1);
            for (int x = 0; x < width; x++) pMask[x] = midcov;
            if (cx1 < rx1) pMask[0] = (byte) dblToMask(y1 * x1);
            if (cx2 > rx2) pMask[width - 1] = (byte) dblToMask(y1 * x2);
            emit(cx1, cyy, pMask, 0, 1, width, 1);
            cyy++;
        }
        // "left fract, solid middle, right fract"
        if (cyy < ry2 && cyy < cy2) {
            final int midh = ((ry2 < cy2) ? ry2 : cy2) - cyy;
            int midx = cx1;
            int midRowY = cyy;
            if (midx < rx1) {
                pMask[0] = (byte) dblToMask(x1);
                emit(midx, midRowY, pMask, 0, 0, 1, midh);
                midx++;
            }
            if (midx < rx2 && midx < cx2) {
                final int midw = ((rx2 < cx2) ? rx2 : cx2) - midx;
                emit(midx, midRowY, null, 0, 0, midw, midh);
                midx += midw;
            }
            if (midx < cx2) {
                pMask[0] = (byte) dblToMask(x2);
                emit(midx, midRowY, pMask, 0, 0, 1, midh);
            }
            cyy += midh;
        }
        // "bottom fractional row"
        if (cyy < cy2) {
            final byte midcov = (byte) dblToMask(y2);
            for (int x = 0; x < width; x++) pMask[x] = midcov;
            if (cx1 < rx1) pMask[0] = (byte) dblToMask(y2 * x1);
            if (cx2 > rx2) pMask[width - 1] = (byte) dblToMask(y2 * x2);
            emit(cx1, cyy, pMask, 0, 1, width, 1);
        }
    }

    // ============================ EdgeInfo ============================
    private static final class EdgeInfo {
        double x, y, xbot, ybot, xnexty, ynextx, xnextx, linedx, celldx, celldy;
        boolean isTrailing;
    }

    private static boolean storeEdge(EdgeInfo e, double x, double y, double dx, double dy,
                                     int cx1, int cy1, int cx2, int cy2, boolean isTrailing) {
        double xbot = x + dx;
        double ybot = y + dy;
        boolean ret;
        e.x = x; e.y = y; e.xbot = xbot; e.ybot = ybot;
        if (dy > MIN_DELTA && ybot > cy1 && y < cy2 && xbot == xbot
            && (x < cx2 || xbot < cx2)) {
            if (dx < -MIN_DELTA || dx > MIN_DELTA) {
                double linedx = dx / dy;
                double celldy = dy / dx;
                double nextx;
                if (y < cy1) {
                    e.x = x = x + (cy1 - y) * linedx;
                    e.y = y = cy1;
                }
                e.linedx = linedx;
                if (dx < 0) {
                    e.celldx = -1.0;
                    e.celldy = -celldy;
                    e.xnextx = nextx = Math.ceil(x) - 1.0;
                } else {
                    e.celldx = +1.0;
                    e.celldy = celldy;
                    e.xnextx = nextx = Math.floor(x) + 1.0;
                }
                e.ynextx = y + (nextx - x) * celldy;
                e.xnexty = x + ((Math.floor(y) + 1) - y) * linedx;
            } else {
                if (y < cy1) { e.y = y = cy1; }
                e.xbot = x;
                e.linedx = 0.0; e.celldx = 0.0; e.celldy = 1.0;
                e.xnextx = x; e.xnexty = x; e.ynextx = ybot;
            }
            ret = true;
        } else {
            e.ybot = y;
            e.linedx = dx; e.celldx = dx; e.celldy = 0.0;
            e.xnextx = xbot; e.xnexty = xbot; e.ynextx = y;
            ret = false;
        }
        e.isTrailing = isTrailing;
        return ret;
    }

    private static boolean storePgram(EdgeInfo[] ed, int leftOff, int rightOff,
                                      double x, double y, double dx1, double dy1,
                                      double dx2, double dy2,
                                      int cx1, int cy1, int cx2, int cy2, boolean inverted) {
        boolean ret = false;
        ret = storeEdge(ed[leftOff],     x,       y,       dx1, dy1, cx1, cy1, cx2, cy2, inverted) || ret;
        ret = storeEdge(ed[leftOff + 1], x + dx1, y + dy1, dx2, dy2, cx1, cy1, cx2, cy2, inverted) || ret;
        ret = storeEdge(ed[rightOff],    x,       y,       dx2, dy2, cx1, cy1, cx2, cy2, !inverted) || ret;
        ret = storeEdge(ed[rightOff + 1],x + dx2, y + dy2, dx1, dy1, cx1, cy1, cx2, cy2, !inverted) || ret;
        return ret;
    }

    // INSERT_ACCUM: returns updated {imin, imax} (passed through an int[2] array).
    private static void insertAccum(float[] pAccum, int[] minmax,
                                    double X0, double Y0, double X1, double Y1,
                                    int CX1, int CX2, double MULT) {
        double xmid = (X0 + X1) * 0.5;
        if (xmid < CX2) {
            double sliceh = (Y1 - Y0);
            double slicearea;
            int i;
            if (xmid < CX1) {
                i = 0;
                slicearea = sliceh;
            } else {
                double xpos = Math.floor(xmid);
                i = ((int) xpos) - CX1;
                slicearea = (xpos + 1 - xmid) * sliceh;
            }
            if (minmax[0] > i) minmax[0] = i;
            pAccum[i++] += (float) (MULT * slicearea);
            pAccum[i++] += (float) (MULT * (sliceh - slicearea));
            if (minmax[1] < i) minmax[1] = i;
        }
    }

    private static void accumEdge(EdgeInfo e, float[] pAccum, int[] minmax,
                                  int CX1, int CY1, int CX2, int CY2) {
        double x, y, xnext, ynext, xlast, ylast, dx, dy, mult;
        y = e.y;
        dy = e.celldy;
        ylast = e.ybot;
        if (ylast <= CY1 || y >= CY2 || dy == 0.0) {
            return;
        }
        x = e.x;
        dx = e.celldx;
        if (ylast > CY2) {
            ylast = CY2;
            xlast = e.xnexty;
        } else {
            xlast = e.xbot;
        }
        xnext = e.xnextx;
        ynext = e.ynextx;
        mult = e.isTrailing ? -1.0 : 1.0;
        while (ynext <= ylast) {
            insertAccum(pAccum, minmax, x, y, xnext, ynext, CX1, CX2, mult);
            x = xnext; y = ynext; xnext += dx; ynext += dy;
        }
        e.ynextx = ynext;
        e.xnextx = xnext;
        insertAccum(pAccum, minmax, x, y, xlast, ylast, CX1, CX2, mult);
        e.x = xlast;
        e.y = ylast;
        e.xnexty = xlast + e.linedx;
    }

    // ============================ fillAAPgram ============================
    private void fillAAPgram(double x1, double y1, double dx1, double dy1,
                             double dx2, double dy2) {
        int width = cx2 - cx1;
        EdgeInfo[] edges = newEdges(4);
        if (!storePgram(edges, 0, 2, x1, y1, dx1, dy1, dx2, dy2, cx1, cy1, cx2, cy2, false)) {
            return;
        }
        float[] pAccum = new float[width + 2];
        final byte[] pMask = new byte[Math.max(width, 1)];
        int cyy = cy1;
        final int[] lmm = new int[2], rmm = new int[2];
        while (cyy < cy2) {
            lmm[0] = rmm[0] = width + 2; lmm[1] = rmm[1] = 0;
            accumEdge(edges[0], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[1], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[2], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[3], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            int lmin = lmm[0], lmax = lmm[1], rmin = rmm[0], rmax = rmm[1];
            if (lmax > width) lmax = width;
            if (rmax > width) rmax = width;
            if (rmin <= lmax) lmax = rmax;

            int x = lmin, moff = 0;
            double accum = 0.0;
            int lastcov = 0;
            while (x < lmax) {
                accum += pAccum[x]; pAccum[x] = 0.0f;
                lastcov = dblToMask(accum); pMask[moff++] = (byte) lastcov;
                x++;
            }
            if (lastcov == 0xFF) {
                if (moff > 0) { emit(cx1 + (x - moff), cyy, pMask, 0, 1, moff, 1); moff = 0; }
                int endx = (rmin < rmax) ? rmin : width;
                if (x < endx) {
                    emit(cx1 + x, cyy, null, 0, 0, endx - x, 1);
                    x = endx;
                }
            } else if (lastcov > 0 && rmin >= rmax) {
                rmax = width;
            }
            while (x < rmax) {
                accum += pAccum[x]; pAccum[x] = 0.0f;
                pMask[moff++] = (byte) dblToMask(accum);
                x++;
            }
            if (moff > 0) emit(cx1 + (x - moff), cyy, pMask, 0, 1, moff, 1);
            cyy++;
        }
    }

    // ============================ drawAAPgram ============================
    private void drawAAPgram(double ox0, double oy0,
                             double dx1, double dy1, double dx2, double dy2,
                             double ldx1, double ldy1, double ldx2, double ldy2) {
        int width = cx2 - cx1;
        EdgeInfo[] edges = newEdges(8);
        if (!storePgram(edges, 0, 6, ox0, oy0,
                        dx1 + ldx1, dy1 + ldy1, dx2 + ldx2, dy2 + ldy2,
                        cx1, cy1, cx2, cy2, false)) {
            return;
        }
        storePgram(edges, 2, 4, ox0 + ldx1 + ldx2, oy0 + ldy1 + ldy2,
                   dx1 - ldx1, dy1 - ldy1, dx2 - ldx2, dy2 - ldy2,
                   cx1, cy1, cx2, cy2, true);

        float[] pAccum = new float[width + 2];
        final byte[] pMask = new byte[Math.max(width, 1)];
        int cyy = cy1;
        final int[] lmm = new int[2], rmm = new int[2];
        while (cyy < cy2) {
            lmm[0] = rmm[0] = width + 2; lmm[1] = rmm[1] = 0;
            accumEdge(edges[0], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[1], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[2], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[3], pAccum, lmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[4], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[5], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[6], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            accumEdge(edges[7], pAccum, rmm, cx1, cyy, cx2, cyy + 1);
            int lmin = lmm[0], lmax = lmm[1], rmin = rmm[0], rmax = rmm[1];
            if (lmax > width) lmax = width;
            if (rmax > width) rmax = width;
            if (rmin <= lmax) lmax = rmax;

            int x = lmin, moff = 0;
            double accum = 0.0;
            int lastcov = 0;
            while (x < lmax) {
                accum += pAccum[x]; pAccum[x] = 0.0f;
                lastcov = dblToMask(accum); pMask[moff++] = (byte) lastcov;
                x++;
            }
            if (lastcov == 0 || lastcov == 0xFF) {
                if (moff > 0) { emit(cx1 + (x - moff), cyy, pMask, 0, 1, moff, 1); moff = 0; }
                int endx = (rmin < rmax) ? rmin : width;
                if (x < endx) {
                    if (lastcov == 0xFF) emit(cx1 + x, cyy, null, 0, 0, endx - x, 1);
                    x = endx;
                }
            } else if (rmin >= rmax) {
                rmax = width;
            }
            while (x < rmax) {
                accum += pAccum[x]; pAccum[x] = 0.0f;
                lastcov = dblToMask(accum); pMask[moff++] = (byte) lastcov;
                x++;
            }
            if (moff > 0) emit(cx1 + (x - moff), cyy, pMask, 0, 1, moff, 1);
            if (lastcov == 0xFF && x < width) emit(cx1 + x, cyy, null, 0, 0, width - x, 1);
            cyy++;
        }
    }

    private static EdgeInfo[] newEdges(int n) {
        EdgeInfo[] e = new EdgeInfo[n];
        for (int i = 0; i < n; i++) e[i] = new EdgeInfo();
        return e;
    }

    // ============================ public entry points ============================

    /**
     * FILL of a parallelogram (native FillAAPgram). For an axis-aligned rect
     * (dy1==0&&dx2==0 or dx1==0&&dy2==0) => fillAARect. Writes the coverage
     * into `mask` (byte[W*H]); returns the absolute bbox in bbox[4] (x1/y1
     * exclusive) or false if nothing was rendered.
     */
    public static boolean fillPgram(double x0, double y0, double dx1, double dy1,
                                    double dx2, double dy2,
                                    byte[] mask, int W, int H, int[] bbox) {
        if ((dy1 == 0 && dx1 == 0) || (dy2 == 0 && dx2 == 0)) return false;
        // SORT_PGRAM
        double[] s = sortPgram(x0, y0, dx1, dy1, dx2, dy2);
        x0 = s[0]; y0 = s[1]; dx1 = s[2]; dy1 = s[3]; dx2 = s[4]; dy2 = s[5];
        // PGRAM_MIN_MAX (AA=true)
        int[] mm = pgramMinMax(x0, dx1, dx2, true);
        int ix1 = mm[0], ix2 = mm[1];
        int iy1 = (int) Math.floor(y0);
        int iy2 = (int) Math.ceil(y0 + dy1 + dy2);

        PgramAA p = new PgramAA(mask, W, H);
        if (!p.setBounds(ix1, iy1, ix2, iy2)) return false;

        if (dy1 == 0 && dx2 == 0) {
            if (dx1 < 0) { x0 += dx1; dx1 = -dx1; }
            p.fillAARect(x0, y0, x0 + dx1, y0 + dy2);
        } else if (dx1 == 0 && dy2 == 0) {
            if (dx2 < 0) { x0 += dx2; dx2 = -dx2; }
            p.fillAARect(x0, y0, x0 + dx2, y0 + dy1);
        } else {
            p.fillAAPgram(x0, y0, dx1, dy1, dx2, dy2);
        }
        return p.commitBbox(bbox);
    }

    /**
     * DRAW of a parallelogram (native DrawAAPgram) - inner/outer ring.
     * lw1,lw2 = half-width ratios (already = lw/len). Delegates to fillPgram
     * (outer) if lw1>=1||lw2>=1.
     */
    public static boolean drawPgram(double x0, double y0, double dx1, double dy1,
                                    double dx2, double dy2, double lw1, double lw2,
                                    byte[] mask, int W, int H, int[] bbox) {
        if ((dy1 == 0 && dx1 == 0) || (dy2 == 0 && dx2 == 0)) return false;
        // SORT_PGRAM (swap lw1/lw2 if dxy1/dxy2 were exchanged)
        double[] s = sortPgramLw(x0, y0, dx1, dy1, dx2, dy2, lw1, lw2);
        x0 = s[0]; y0 = s[1]; dx1 = s[2]; dy1 = s[3]; dx2 = s[4]; dy2 = s[5];
        lw1 = s[6]; lw2 = s[7];

        double ldx1 = dx1 * lw1, ldy1 = dy1 * lw1, ldx2 = dx2 * lw2, ldy2 = dy2 * lw2;
        double ox0 = x0 - (ldx1 + ldx2) / 2.0;
        double oy0 = y0 - (ldy1 + ldy2) / 2.0;

        if (lw1 >= 1.0 || lw2 >= 1.0) {
            return fillPgram(ox0, oy0, dx1 + ldx1, dy1 + ldy1, dx2 + ldx2, dy2 + ldy2,
                             mask, W, H, bbox);
        }

        int[] mm = pgramMinMax(ox0, dx1 + ldx1, dx2 + ldx2, true);
        int ix1 = mm[0], ix2 = mm[1];
        int iy1 = (int) Math.floor(oy0);
        int iy2 = (int) Math.ceil(oy0 + dy1 + ldy1 + dy2 + ldy2);

        PgramAA p = new PgramAA(mask, W, H);
        if (!p.setBounds(ix1, iy1, ix2, iy2)) return false;
        p.drawAAPgram(ox0, oy0, dx1, dy1, dx2, dy2, ldx1, ldy1, ldx2, ldy2);
        return p.commitBbox(bbox);
    }

    private boolean setBounds(int ix1, int iy1, int ix2, int iy2) {
        // clip = full frame [0,0,W,H] intersected with [ix1,iy1,ix2,iy2]
        cx1 = Math.max(0, ix1); cy1 = Math.max(0, iy1);
        cx2 = Math.min(W, ix2); cy2 = Math.min(H, iy2);
        return cx2 > cx1 && cy2 > cy1;
    }

    private boolean commitBbox(int[] bbox) {
        if (bx1 <= bx0 || by1 <= by0) return false;
        if (bbox != null) { bbox[0] = bx0; bbox[1] = by0; bbox[2] = bx1; bbox[3] = by1; }
        return true;
    }

    private static double[] sortPgram(double x0, double y0, double dx1, double dy1,
                                      double dx2, double dy2) {
        if (dy1 < 0) { x0 += dx1; y0 += dy1; dx1 = -dx1; dy1 = -dy1; }
        if (dy2 < 0) { x0 += dx2; y0 += dy2; dx2 = -dx2; dy2 = -dy2; }
        if (dx1 * dy2 > dx2 * dy1) {
            double v;
            v = dx1; dx1 = dx2; dx2 = v;
            v = dy1; dy1 = dy2; dy2 = v;
        }
        return new double[]{ x0, y0, dx1, dy1, dx2, dy2 };
    }

    private static double[] sortPgramLw(double x0, double y0, double dx1, double dy1,
                                        double dx2, double dy2, double lw1, double lw2) {
        if (dy1 < 0) { x0 += dx1; y0 += dy1; dx1 = -dx1; dy1 = -dy1; }
        if (dy2 < 0) { x0 += dx2; y0 += dy2; dx2 = -dx2; dy2 = -dy2; }
        if (dx1 * dy2 > dx2 * dy1) {
            double v;
            v = dx1; dx1 = dx2; dx2 = v;
            v = dy1; dy1 = dy2; dy2 = v;
            v = lw1; lw1 = lw2; lw2 = v;
        }
        return new double[]{ x0, y0, dx1, dy1, dx2, dy2, lw1, lw2 };
    }

    private static int[] pgramMinMax(double v0, double dv1, double dv2, boolean AA) {
        double vmin, vmax;
        if (dv1 < 0) { vmin = v0 + dv1; vmax = v0; }
        else { vmin = v0; vmax = v0 + dv1; }
        if (dv2 < 0) vmin += dv2; else vmax += dv2;
        int bmin, bmax;
        if (AA) { bmin = (int) Math.floor(vmin); bmax = (int) Math.ceil(vmax); }
        else { bmin = (int) Math.floor(vmin + 0.5); bmax = (int) Math.floor(vmax + 0.5); }
        return new int[]{ bmin, bmax };
    }
}
