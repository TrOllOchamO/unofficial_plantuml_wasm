// PROVENANCE: VERBATIM port of mediaLib's bilinear path (libmlib_image, OpenJDK).
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageScanPoly.c (mlib_AffineEdges)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_c_ImageAffine_BL.c (mlib_ImageAffine_u8_4ch_bl)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageAffineEdge.c (mlib_ImageAffineEdgeExtend_BL)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageAffine.c (mlib_ImageAffine_alltypes)
// Category: PORT (JDK). Called by the PortableImageTeaVM.scale overlay (hint
// BILINEAR) to reproduce the CLI's AffineTransformOp(TYPE_BILINEAR).filter:
// awt_ImagingLib.c routes INT rasters to mlib_ImageAffine(...,
// MLIB_EDGE_SRC_EXTEND), 4 u8 channels = the int's 4 byte lanes (symmetric
// => endianness-independent). MLIB_SHIFT=16. Validated 0 diff vs the container
// JDK 25's AffineTransformOp: 3983 random cases (sizes 1..40, factors 0.15..8,
// RGB and ARGB), 35.5 M pixels.
//
// C pointers become indices: lineAddr[i] == row clamp(i,0,sh-1) (verbatim
// construction of the table in mlib_AffineEdges); srcPixelPtr2 =
// ptr + stride == row ySrc+1 (guaranteed interior by the kw=kh=2 clip).
/*
 * Copyright (c) 1997, 2025, Oracle and/or its affiliates. All rights reserved.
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

public final class MlibAffineBL {

    private MlibAffineBL() {}


    private static final int MLIB_SHIFT = 16;
    private static final int MLIB_PREC = 1 << MLIB_SHIFT;
    private static final int MLIB_MASK = MLIB_PREC - 1;
    private static final int MLIB_ROUND = 1 << (MLIB_SHIFT - 1);
    private static final int MLIB_SIGN_SHIFT = 31;

    /** State of mlib_affine_param after mlib_AffineEdges. */
    private static final class Param {
        int[] leftEdges, rightEdges, xStarts, yStarts;
        int yStart, yFinish, dX, dY;
        boolean skip;      // (xClip >= wClip) || ... : nothing to render
    }

    /** mlib_ImageAffine_alltypes, BILINEAR filter, SRC_EXTEND edge, 4ch u8. */
    public static void affine(int[] src, int sw, int sh,
                              int[] dst, int dw, int dh,
                              double a, double b, double tx,
                              double c, double d, double ty) {
        // kw = kh = 2, kw1 = kh1 = 0 (MLIB_BILINEAR)
        Param p = affineEdges(sw, sh, dw, dh, 2, 2, 0, 0, /*edge>=0*/ true, a, b, tx, c, d, ty);
        if (p == null) return;
        if (!p.skip)
            bl4ch(src, sw, sh, dst, dw, p);
        // edges: param_e = mlib_AffineEdges(..., edge = -1, ...)
        Param pe = affineEdges(sw, sh, dw, dh, 2, 2, 0, 0, /*edge>=0*/ false, a, b, tx, c, d, ty);
        if (pe == null) return;
        edgeExtendBL(src, sw, sh, dst, dw, p, pe);
    }

    /** mlib_AffineEdges (mlib_ImageScanPoly.c), shiftx = shifty = MLIB_SHIFT.
     *  edgePositive == true  : SRC_EXTEND edge (interior clip, delta -0.5);
     *  edgePositive == false : edge -1 (full source box, delta 0). */
    private static Param affineEdges(int srcWidth, int srcHeight, int dstWidth, int dstHeight,
                                     int kw, int kh, int kw1, int kh1, boolean edgePositive,
                                     double a, double b, double tx, double c, double d, double ty) {
        final int shiftx = MLIB_SHIFT, shifty = MLIB_SHIFT;
        Param param = new Param();
        int yStart = 0, yFinish = -1, dX = 0, dY = 0;

        if (!(isFinite(a) && isFinite(b) && isFinite(c) && isFinite(d) && isFinite(tx) && isFinite(ty)))
            return null;
        if (srcWidth >= (1 << 15) || srcHeight >= (1 << 15))
            return null;
        double div = a * d - b * c;
        if (div == 0.0)
            return null;

        int[] leftEdges = new int[dstHeight];
        int[] rightEdges = new int[dstHeight];
        int[] xStarts = new int[dstHeight];
        int[] yStarts = new int[dstHeight];

        double delta = 0.;
        double minX, minY, maxX, maxY;
        if (!edgePositive) {                                     /* process edges */
            minX = 0;
            minY = 0;
            maxX = srcWidth;
            maxY = srcHeight;
        } else {
            if (kw > 1)
                delta = -0.5;                                    /* for MLIB_NEAREST filter delta = 0. */
            minX = (kw1 - delta);
            minY = (kh1 - delta);
            maxX = srcWidth - ((kw - 1) - (kw1 - delta));
            maxY = srcHeight - ((kh - 1) - (kh1 - delta));
            // (no MLIB_EDGE_SRC_PADDED here)
        }

        double xClip = minX, yClip = minY, wClip = maxX, hClip = maxY;

        param.leftEdges = leftEdges;
        param.rightEdges = rightEdges;
        param.xStarts = xStarts;
        param.yStarts = yStarts;
        param.yStart = yStart;
        param.yFinish = yFinish;

        if ((xClip >= wClip) || (yClip >= hClip)) {
            param.skip = true;
            return param;
        }

        double a2 = d;
        double b2 = -b;
        double tx2 = (-d * tx + b * ty);
        double c2 = -c;
        double d2 = a;
        double ty2 = (c * tx - a * ty);

        double dx = a2;
        double dy = c2;

        tx -= 0.5;
        ty -= 0.5;

        double[][] coords = new double[4][2];
        coords[0][0] = xClip * a + yClip * b + tx;
        coords[0][1] = xClip * c + yClip * d + ty;
        coords[2][0] = wClip * a + hClip * b + tx;
        coords[2][1] = wClip * c + hClip * d + ty;
        if (div > 0) {
            coords[1][0] = wClip * a + yClip * b + tx;
            coords[1][1] = wClip * c + yClip * d + ty;
            coords[3][0] = xClip * a + hClip * b + tx;
            coords[3][1] = xClip * c + hClip * d + ty;
        } else {
            coords[3][0] = wClip * a + yClip * b + tx;
            coords[3][1] = wClip * c + yClip * d + ty;
            coords[1][0] = xClip * a + hClip * b + tx;
            coords[1][1] = xClip * c + hClip * d + ty;
        }

        int topIdx = 0;
        for (int i = 1; i < 4; i++)
            if (coords[i][1] < coords[topIdx][1])
                topIdx = i;

        double dTop = coords[topIdx][1];
        int top = sat32(dTop);
        int bot = -1;

        if (top >= dstHeight) {
            param.skip = true;
            return param;
        }

        if (dTop >= 0.0) {
            if (dTop == top) {
                double xLeft = coords[topIdx][0];
                double xRight = coords[topIdx][0];
                int nextIdx = (topIdx + 1) & 0x3;
                if (dTop == coords[nextIdx][1]) {
                    double x = coords[nextIdx][0];
                    xLeft = (xLeft <= x) ? xLeft : x;
                    xRight = (xRight >= x) ? xRight : x;
                }
                nextIdx = (topIdx - 1) & 0x3;
                if (dTop == coords[nextIdx][1]) {
                    double x = coords[nextIdx][0];
                    xLeft = (xLeft <= x) ? xLeft : x;
                    xRight = (xRight >= x) ? xRight : x;
                }
                int t = sat32(xLeft);
                leftEdges[top] = (t >= xLeft) ? t : ++t;
                if (xLeft >= Integer.MAX_VALUE)
                    leftEdges[top] = Integer.MAX_VALUE;
                rightEdges[top] = sat32(xRight);
            } else
                top++;
        } else
            top = 0;

        for (int i = 0; i < 2; i++) {
            double dY1 = coords[(topIdx - i) & 0x3][1];
            double dX1 = coords[(topIdx - i) & 0x3][0];
            double dY2 = coords[(topIdx - i - 1) & 0x3][1];
            double dX2 = coords[(topIdx - i - 1) & 0x3][0];
            double x = dX1;
            if (dY1 == dY2) continue;
            double slope = (dX2 - dX1) / (dY2 - dY1);
            if (!isFinite(slope)) continue;
            int y1;
            if (dY1 < 0.0) y1 = 0;
            else y1 = sat32(dY1 + 1);
            int y2 = sat32(dY2);
            if (y2 >= dstHeight) y2 = dstHeight - 1;
            x += slope * (y1 - dY1);
            for (int j = y1; j <= y2; j++) {
                int t = sat32(x);
                leftEdges[j] = (t >= x) ? t : ++t;
                if (x >= Integer.MAX_VALUE)
                    leftEdges[j] = Integer.MAX_VALUE;
                x += slope;
            }
        }

        for (int i = 0; i < 2; i++) {
            double dY1 = coords[(topIdx + i) & 0x3][1];
            double dX1 = coords[(topIdx + i) & 0x3][0];
            double dY2 = coords[(topIdx + i + 1) & 0x3][1];
            double dX2 = coords[(topIdx + i + 1) & 0x3][0];
            double x = dX1;
            if (dY1 == dY2) continue;
            double slope = (dX2 - dX1) / (dY2 - dY1);
            if (!isFinite(slope)) continue;
            int y1;
            if (dY1 < 0.0) y1 = 0;
            else y1 = sat32(dY1 + 1);
            int y2 = sat32(dY2);
            if (y2 >= dstHeight) y2 = dstHeight - 1;
            x += slope * (y1 - dY1);
            for (int j = y1; j <= y2; j++) {
                rightEdges[j] = sat32(x);
                x += slope;
            }
            bot = y2;
        }

        {
            double dxCl = xClip * div;
            double dyCl = yClip * div;
            double dwCl = wClip * div;
            double dhCl = hClip * div;

            int xCl = (int) (xClip + delta);
            int yCl = (int) (yClip + delta);
            int wCl = (int) (wClip + delta);
            int hCl = (int) (hClip + delta);
            // (no MLIB_EDGE_SRC_PADDED)

            div = 1.0 / div;

            int sdx = (int) (a2 * div * (1 << shiftx));
            int sdy = (int) (c2 * div * (1 << shifty));

            if (div > 0) {
                for (int i = top; i <= bot; i++) {
                    int xLeft = leftEdges[i];
                    int xRight = rightEdges[i];
                    int xs, ys, x_e, y_e, x_s, y_s;
                    double dxs, dys, dxe, dye;
                    double xl, ii, xr;

                    xLeft = (xLeft < 0) ? 0 : xLeft;
                    xRight = (xRight >= dstWidth) ? (dstWidth - 1) : xRight;

                    xl = xLeft + 0.5;
                    ii = i + 0.5;
                    xr = xRight + 0.5;
                    dxs = xl * a2 + ii * b2 + tx2;
                    dys = xl * c2 + ii * d2 + ty2;

                    if ((dxs < dxCl) || (dxs >= dwCl) || (dys < dyCl) || (dys >= dhCl)) {
                        dxs += dx;
                        dys += dy;
                        if (xLeft < Integer.MAX_VALUE) xLeft++;
                        if ((dxs < dxCl) || (dxs >= dwCl) || (dys < dyCl) || (dys >= dhCl))
                            xRight = -1;
                    }

                    dxe = xr * a2 + ii * b2 + tx2;
                    dye = xr * c2 + ii * d2 + ty2;

                    if ((dxe < dxCl) || (dxe >= dwCl) || (dye < dyCl) || (dye >= dhCl)) {
                        dxe -= dx;
                        dye -= dy;
                        if (xRight > Integer.MIN_VALUE) xRight--;
                        if ((dxe < dxCl) || (dxe >= dwCl) || (dye < dyCl) || (dye >= dhCl))
                            xRight = -1;
                    }

                    xs = (int) ((dxs * div + delta) * (1 << shiftx));
                    x_s = xs >> shiftx;
                    ys = (int) ((dys * div + delta) * (1 << shifty));
                    y_s = ys >> shifty;

                    if (x_s < xCl) xs = (xCl << shiftx);
                    else if (x_s >= wCl) xs = ((wCl << shiftx) - 1);

                    if (y_s < yCl) ys = (yCl << shifty);
                    else if (y_s >= hCl) ys = ((hCl << shifty) - 1);

                    if (xRight >= xLeft) {
                        x_e = ((xRight - xLeft) * sdx + xs) >> shiftx;
                        y_e = ((xRight - xLeft) * sdy + ys) >> shifty;
                        if ((x_e < xCl) || (x_e >= wCl)) {
                            if (sdx > 0) sdx -= 1; else sdx += 1;
                        }
                        if ((y_e < yCl) || (y_e >= hCl)) {
                            if (sdy > 0) sdy -= 1; else sdy += 1;
                        }
                    }

                    leftEdges[i] = xLeft;
                    rightEdges[i] = xRight;
                    xStarts[i] = xs;
                    yStarts[i] = ys;
                }
            } else {
                for (int i = top; i <= bot; i++) {
                    int xLeft = leftEdges[i];
                    int xRight = rightEdges[i];
                    int xs, ys, x_e, y_e, x_s, y_s;
                    double dxs, dys, dxe, dye;
                    double xl, ii, xr;

                    xLeft = (xLeft < 0) ? 0 : xLeft;
                    xRight = (xRight >= dstWidth) ? (dstWidth - 1) : xRight;

                    xl = xLeft + 0.5;
                    ii = i + 0.5;
                    xr = xRight + 0.5;
                    dxs = xl * a2 + ii * b2 + tx2;
                    dys = xl * c2 + ii * d2 + ty2;

                    if ((dxs > dxCl) || (dxs <= dwCl) || (dys > dyCl) || (dys <= dhCl)) {
                        dxs += dx;
                        dys += dy;
                        if (xLeft < Integer.MAX_VALUE) xLeft++;
                        if ((dxs > dxCl) || (dxs <= dwCl) || (dys > dyCl) || (dys <= dhCl))
                            xRight = -1;
                    }

                    dxe = xr * a2 + ii * b2 + tx2;
                    dye = xr * c2 + ii * d2 + ty2;

                    if ((dxe > dxCl) || (dxe <= dwCl) || (dye > dyCl) || (dye <= dhCl)) {
                        dxe -= dx;
                        dye -= dy;
                        if (xRight > Integer.MIN_VALUE) xRight--;
                        if ((dxe > dxCl) || (dxe <= dwCl) || (dye > dyCl) || (dye <= dhCl))
                            xRight = -1;
                    }

                    xs = (int) ((dxs * div + delta) * (1 << shiftx));
                    x_s = xs >> shiftx;
                    if (x_s < xCl) xs = (xCl << shiftx);
                    else if (x_s >= wCl) xs = ((wCl << shiftx) - 1);

                    ys = (int) ((dys * div + delta) * (1 << shifty));
                    y_s = ys >> shifty;
                    if (y_s < yCl) ys = (yCl << shifty);
                    else if (y_s >= hCl) ys = ((hCl << shifty) - 1);

                    if (xRight >= xLeft) {
                        x_e = ((xRight - xLeft) * sdx + xs) >> shiftx;
                        y_e = ((xRight - xLeft) * sdy + ys) >> shifty;
                        if ((x_e < xCl) || (x_e >= wCl)) {
                            if (sdx > 0) sdx -= 1; else sdx += 1;
                        }
                        if ((y_e < yCl) || (y_e >= hCl)) {
                            if (sdy > 0) sdy -= 1; else sdy += 1;
                        }
                    }

                    leftEdges[i] = xLeft;
                    rightEdges[i] = xRight;
                    xStarts[i] = xs;
                    yStarts[i] = ys;
                }
            }

            dX = sdx;
            dY = sdy;
        }

        while (top <= bot && leftEdges[top] > rightEdges[top])
            top++;
        if (top < bot)
            while (leftEdges[bot] > rightEdges[bot])
                bot--;

        param.yStart = top;
        param.yFinish = bot;
        param.dX = dX;
        param.dY = dY;
        return param;
    }

    /** Clamped row (lineAddr construction of mlib_AffineEdges). */
    private static int lineRow(int i, int sh) {
        if (i < 0) return 0;
        if (i >= sh) return sh - 1;
        return i;
    }

    /** mlib_ImageAffine_u8_4ch_bl: the 4 channels = the int's 4 byte lanes. */
    private static void bl4ch(int[] src, int sw, int sh, int[] dst, int dw, Param p) {
        final int[] leftEdges = p.leftEdges, rightEdges = p.rightEdges;
        final int[] xStarts = p.xStarts, yStarts = p.yStarts;
        final int dX = p.dX, dY = p.dY;

        for (int j = p.yStart; j <= p.yFinish; j++) {
            int xLeft = leftEdges[j];
            int xRight = rightEdges[j];
            int X = xStarts[j];
            int Y = yStarts[j];
            if (xLeft > xRight) continue;

            // GET_POINTERS + LOAD, differential COUNT form per lane.
            int fdx, fdy, ySrc, xSrc;
            int p00, p10, p01, p11;

            fdx = X & MLIB_MASK;
            fdy = Y & MLIB_MASK;
            ySrc = Y >> MLIB_SHIFT;
            xSrc = X >> MLIB_SHIFT;
            X += dX;
            Y += dY;
            int r0 = lineRow(ySrc, sh), r1 = ySrc + 1;
            p00 = src[r0 * sw + xSrc];
            p01 = src[r0 * sw + xSrc + 1];
            p10 = src[r1 * sw + xSrc];
            p11 = src[r1 * sw + xSrc + 1];

            for (int i = xLeft; i <= xRight; i++) {
                int res = 0;
                for (int shiftC = 24; shiftC >= 0; shiftC -= 8) {
                    final int a00 = (p00 >>> shiftC) & 0xFF;
                    final int a10 = (p10 >>> shiftC) & 0xFF;
                    final int a01 = (p01 >>> shiftC) & 0xFF;
                    final int a11 = (p11 >>> shiftC) & 0xFF;
                    final int pix0 = a00 + ((fdy * (a10 - a00) + MLIB_ROUND) >> MLIB_SHIFT);
                    final int pix1 = a01 + ((fdy * (a11 - a01) + MLIB_ROUND) >> MLIB_SHIFT);
                    final int r = pix0 + ((fdx * (pix1 - pix0) + MLIB_ROUND) >> MLIB_SHIFT);
                    res = (res << 8) | (r & 0xFF);       // (DTYPE) res: u8 cast
                }
                if (i < xRight) {
                    fdx = X & MLIB_MASK;
                    fdy = Y & MLIB_MASK;
                    ySrc = Y >> MLIB_SHIFT;
                    xSrc = X >> MLIB_SHIFT;
                    X += dX;
                    Y += dY;
                    r0 = lineRow(ySrc, sh);
                    r1 = ySrc + 1;
                    p00 = src[r0 * sw + xSrc];
                    p01 = src[r0 * sw + xSrc + 1];
                    p10 = src[r1 * sw + xSrc];
                    p11 = src[r1 * sw + xSrc + 1];
                }
                dst[j * dw + i] = res;
            }
        }
    }

    /** mlib_ImageAffineEdgeExtend_BL, type MLIB_BYTE, channels = the int's lanes. */
    private static void edgeExtendBL(int[] src, int sw, int sh, int[] dst, int dw,
                                     Param param, Param param_e) {
        final double scale = 1.0 / (double) MLIB_PREC;
        final int[] leftEdges = param.leftEdges, rightEdges = param.rightEdges;
        final int[] leftEdgesE = param_e.leftEdges, rightEdgesE = param_e.rightEdges;
        final int[] xStartsE = param_e.xStarts, yStartsE = param_e.yStarts;
        final int dX = param_e.dX, dY = param_e.dY;
        final int yStart = param.yStart, yFinish = param.yFinish;
        final int yStartE = param_e.yStart, yFinishE = param_e.yFinish;

        int i;
        for (i = yStartE; i < yStart; i++) {
            edgeBLLine(src, sw, sh, dst, dw, i,
                    leftEdgesE[i], rightEdgesE[i] + 1, xStartsE[i], yStartsE[i], dX, dY, scale);
        }
        for (; i <= yFinish; i++) {
            int xLeftE = leftEdgesE[i];
            int xRightE = rightEdgesE[i] + 1;
            int xLeft = leftEdges[i];
            int xRight = rightEdges[i] + 1;
            if (xLeft < xRight) {
                edgeBLLine(src, sw, sh, dst, dw, i,
                        xLeftE, xLeft, xStartsE[i], yStartsE[i], dX, dY, scale);
            } else {
                xRight = xLeftE;
            }
            edgeBLLine(src, sw, sh, dst, dw, i,
                    xRight, xRightE,
                    xStartsE[i] + dX * (xRight - xLeftE),
                    yStartsE[i] + dY * (xRight - xLeftE), dX, dY, scale);
        }
        for (; i <= yFinishE; i++) {
            edgeBLLine(src, sw, sh, dst, dw, i,
                    leftEdgesE[i], rightEdgesE[i] + 1, xStartsE[i], yStartsE[i], dX, dY, scale);
        }
    }

    /** MLIB_EDGE_BL (one line [Left, Right) ), double arithmetic, u8 cast. */
    private static void edgeBLLine(int[] src, int sw, int sh, int[] dst, int dw,
                                   int line, int left, int right,
                                   int X, int Y, int dX, int dY, double scale) {
        final int size = right - left;
        for (int j = 0; j < size; j++) {
            int ySrc = ((Y - 32768) >> MLIB_SHIFT);
            int xSrc = ((X - 32768) >> MLIB_SHIFT);

            double t = ((X - 32768) & MLIB_MASK) * scale;
            double u = ((Y - 32768) & MLIB_MASK) * scale;

            // deltas in "channels"/"stride" units: here 1 pixel / 1 row.
            int xDelta = ((xSrc + 1 - sw) >> MLIB_SIGN_SHIFT) & 1;
            int yDelta = ((ySrc + 1 - sh) >> MLIB_SIGN_SHIFT) & 1;

            int xFlag = (xSrc >> (MLIB_SIGN_SHIFT - MLIB_SHIFT));
            xSrc = xSrc + (1 & xFlag);
            xDelta = xDelta & ~xFlag;

            int yFlag = (ySrc >> (MLIB_SIGN_SHIFT - MLIB_SHIFT));
            ySrc = ySrc + (1 & yFlag);
            yDelta = yDelta & ~yFlag;

            final int row = lineRow(ySrc, sh);
            final int base = row * sw + xSrc;
            final int p00 = src[base];
            final int p01 = src[base + xDelta];
            final int p10 = src[base + yDelta * sw];
            final int p11 = src[base + yDelta * sw + xDelta];

            int res = 0;
            for (int shiftC = 24; shiftC >= 0; shiftC -= 8) {
                final double a00 = (p00 >>> shiftC) & 0xFF;
                final double a01 = (p01 >>> shiftC) & 0xFF;
                final double a10 = (p10 >>> shiftC) & 0xFF;
                final double a11 = (p11 >>> shiftC) & 0xFF;
                final double pix0 = (a00 * (1 - t) + a01 * t) * (1 - u)
                                  + (a10 * (1 - t) + a11 * t) * u;
                res = (res << 8) | (((int) pix0) & 0xFF);   // (mlib_u8) pix0
            }
            dst[line * dw + left + j] = res;

            X += dX;
            Y += dY;
        }
    }

    private static boolean isFinite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    /** SAT_32: saturating double->s32 cast (the Java cast already saturates). */
    private static int sat32(double v) {
        return (int) v;
    }
}
