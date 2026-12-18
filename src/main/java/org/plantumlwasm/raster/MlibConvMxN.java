// PROVENANCE: VERBATIM port of mediaLib's ConvolveOp path (libmlib_image, OpenJDK).
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/awt/medialib/awt_ImagingLib.c (Java_sun_awt_image_ImagingLib_convolveBI, getMlibEdgeHint)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageConvKernelConvert.c (mlib_ImageConvKernelConvert)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_c_ImageConvVersion.c (mlib_ImageConvVersion)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageConvMxN.c (mlib_ImageConvMxN, mlib_ImageConvMxN_f)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageClipping.c (mlib_ImageClippingMxN)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_ImageConv_8nw.c (mlib_i_convMxNnw_u8, IMG_TYPE 1)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libmlib_image/mlib_c_ImageConvCopyEdge.c (mlib_ImageConvCopyEdge)
// Category: PORT (JDK). Called by the java.awt.image.ConvolveOp.filter shim
// to reproduce the CLI's convolution (ImagingLib.filter -> native mlib):
// ditaa shadow blur (BitmapRenderer, uniform 6x6 kernel, EDGE_NO_OP) and
// DriverShadowedG2d. The BufferedImage's INT rasters = 4 u8 channels (the
// int's 4 byte lanes; the conv is per-channel => endianness-independent).
//
// The CLI's exact path for an INT raster (BYTE 4ch): ConvKernelConvert picks
// scale via ilogb(sum) then, since mlib_ImageConvVersion != 0 (the "i386"
// version), ROUNDS the coefficients to the nearest 2^(scale-8) and shifts
// them back up 8 bits; mlib_convMxNnw_u8 then routes to the INTEGER variant
// mlib_i_convMxNnw_u8 (k[i] = kernel[i] >> 8, s32 accumulation, result
// >> (scale-8), clamp 0..255). The borders (kw1 columns/rows) are copied
// from src (EDGE_NO_OP -> MLIB_EDGE_DST_COPY_SRC) or zeroed.
//
// C pointers become indices into a u8 plane of stride sll = 4*w, with an
// 8-pixel end margin: the kw block's p2..p7 prefetch may read up to 5 pixels
// beyond the useful window (C-defined read inside the image, values never
// consumed for kw < 7); same for k0..k6 beyond a small kernel (zero margin,
// never consumed).
/*
 * Copyright (c) 1997, 2026, Oracle and/or its affiliates. All rights reserved.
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

public final class MlibConvMxN {

    private MlibConvMxN() {}

    /** java.awt.image.ConvolveOp constants. */
    public static final int EDGE_ZERO_FILL = 0;
    public static final int EDGE_NO_OP = 1;

    private static final int MAX_KER = 7;

    /** Java_sun_awt_image_ImagingLib_convolveBI for two INT rasters of the
     *  same dimensions (the only case reached: ditaa and DriverShadowedG2d
     *  filter image -> destination created identically). Returns false where
     *  the native returns 0 (the JDK then throws ImagingOpException). */
    public static boolean convolveBI(int[] src, int[] dst, int width, int height,
                                     float[] kern, int kwidth, int kheight, int edgeHint) {
        final int klen = kern.length;
        final int w = ((kwidth & 0x1) == 0) ? kwidth + 1 : kwidth;
        final int h = ((kheight & 0x1) == 0) ? kheight + 1 : kheight;

        // 180 flip + max (mediaLib does not flip the kernel back) + d64 values.
        final double[] dkern = new double[w * h];
        float kmax = kern[klen - 1];
        int i = klen - 1;
        for (int y = 0; y < kheight; y++) {
            for (int x = 0; x < kwidth; x++, i--) {
                dkern[y * w + x] = kern[i];
                if (kern[i] > kmax) {
                    kmax = kern[i];
                }
            }
        }

        if (kmax > (1 << 16)) {
            return false;
        }

        final int[] kdata = new int[w * h];
        final int scale = convKernelConvertByte(kdata, dkern, w, h);
        if (scale < 0) {
            return false;
        }

        final int cmask = (1 << 4) - 1;
        final int edge = (edgeHint == EDGE_NO_OP) ? 1 /* DST_COPY_SRC */ : 0 /* DST_FILL_ZERO */;

        // mlib_ImageConvMxN: BYTE => 16 <= scale <= 31.
        if (scale < 16 || scale > 31) {
            return false;
        }

        return convMxN_f(dst, src, width, height, kdata, w, h,
                (w - 1) / 2, (h - 1) / 2, scale, cmask, edge);
    }

    /** mlib_ImageConvKernelConvert, MLIB_BYTE branch. Returns the scale,
     *  or -1 for MLIB_FAILURE. */
    private static int convKernelConvertByte(int[] ikernel, double[] fkernel, int m, int n) {
        double sum_pos = 0;
        double sum_neg = 0;

        for (int i = 0; i < m * n; i++) {
            if (fkernel[i] > 0)
                sum_pos += fkernel[i];
            else
                sum_neg -= fkernel[i];
        }

        double sum = (sum_pos > sum_neg) ? sum_pos : sum_neg;
        int scale = mlib_ilogb(sum);
        scale++;

        scale = 31 - scale;

        if (scale <= 16)
            return -1;
        if (scale > 31)
            scale = 31;

        final int chk_flag = convVersionByte(m, n, scale);

        if (chk_flag == 0) {
            final double norm = (1L << scale);
            for (int i = 0; i < m * n; i++) {
                ikernel[i] = clampS32(fkernel[i] * norm);
            }
            return scale;
        }

        // try to round coefficients; scale1 = 8 for MLIB_BYTE (chk_flag != 3)
        final int scale1 = 8;
        final double norm = (1L << (scale - scale1));

        for (int i = 0; i < m * n; i++) {
            if (fkernel[i] > 0)
                ikernel[i] = (int) (fkernel[i] * norm + 0.5);
            else
                ikernel[i] = (int) (fkernel[i] * norm - 0.5);
        }

        int isum_pos = 0;
        int isum_neg = 0;
        int test = 0;

        for (int i = 0; i < m * n; i++) {
            if (ikernel[i] > 0)
                isum_pos += ikernel[i];
            else
                isum_neg -= ikernel[i];
        }

        final int isum = (isum_pos > isum_neg) ? isum_pos : isum_neg;

        if (isum >= (1 << (31 - scale1)))
            test = 1;

        if (test == 1) {  // rounding according scale1 cause overflow, truncate instead of round
            for (int i = 0; i < m * n; i++)
                ikernel[i] = ((int) (fkernel[i] * norm)) << scale1;
        } else {          // rounding is Ok
            for (int i = 0; i < m * n; i++)
                ikernel[i] = ikernel[i] << scale1;
        }

        return scale;
    }

    /** mlib_ImageConvVersion (mlib_c_ImageConvVersion.c), MLIB_BYTE branch:
     *  0 = "C" version (floating), 2 = "i386" version (integer). */
    private static int convVersionByte(int m, int n, int scale) {
        final double dscale = 1.0 / (1L << scale); /* 16 < scale <= 31 */
        if ((m * n * dscale * 32768.0) > 8 /* MAX_U8 */)
            return 0;
        return 2;
    }

    private static int mlib_ilogb(double x) {
        return Math.getExponent(x);
    }

    private static int clampS32(double src) {
        double s0 = src;
        if (s0 > (double) Integer.MAX_VALUE) s0 = (double) Integer.MAX_VALUE;
        if (s0 < (double) Integer.MIN_VALUE) s0 = (double) Integer.MIN_VALUE;
        return (int) s0;
    }

    /** mlib_ImageConvMxN_f for src/dst of the SAME dimensions:
     *  mlib_ImageClippingMxN degenerates into dx_l=dm, dx_r=m-1-dm, dy_t=dn,
     *  dy_b=n-1-dn, inner images = whole images. */
    private static boolean convMxN_f(int[] dst, int[] src, int width, int height,
                                     int[] kernel, int m, int n, int dm, int dn,
                                     int scale, int cmask, int edge) {
        if (m < 1 || n < 1 || dm < 0 || dm > m - 1 || dn < 0 || dn > n - 1)
            return false;

        final int dx_l = dm;
        final int dx_r = m - 1 - dm;
        final int dy_t = dn;
        final int dy_b = n - 1 - dn;

        int edgeLocal = edge;
        if (dx_l + dx_r + dy_t + dy_b == 0)
            edgeLocal = -1; /* MLIB_EDGE_DST_NO_WRITE */

        // 4-channel u8 planes with prefetch margin (see header).
        final byte[] sbuf = toPlane(src, width, height);
        final byte[] dbuf = toPlane(dst, width, height);

        if (width >= m && height >= n) {
            iConvMxNnwU8(dbuf, sbuf, width, height, kernel, m, n, dm, dn, scale, cmask);
        }

        switch (edgeLocal) {
            case 0: /* MLIB_EDGE_DST_FILL_ZERO */
                convZeroEdge(dbuf, width, height, dx_l, dx_r, dy_t, dy_b, cmask);
                break;
            case 1: /* MLIB_EDGE_DST_COPY_SRC */
                convCopyEdge(dbuf, sbuf, width, height, dx_l, dx_r, dy_t, dy_b, cmask);
                break;
            default:
                break;
        }

        fromPlane(dbuf, dst, width, height);
        return true;
    }

    /** mlib_i_convMxNnw_u8 (mlib_ImageConv_8nw.c, CONV_FUNC_I(MxN), IMG_TYPE 1).
     *  shift1 = 8, shift2 = scale - 8, k[i] = kernel[i] >> 8,
     *  STORE_RES: x >>= shift2 then clamp 0..255 (val & 0xffffff00 test). */
    private static void iConvMxNnwU8(byte[] adr_dst, byte[] adr_src, int width, int height,
                                     int[] kernel, int m, int n, int dm, int dn,
                                     int scale, int cmask) {
        final int shift1 = 8;
        final int shift2 = scale - shift1;

        final int nchannel = 4;
        final int chan1 = nchannel;
        final int chan2 = chan1 + chan1;

        final int sll = width * 4;
        final int dll = width * 4;

        int wid = width - (m - 1);
        int hgt = height - (n - 1);
        int adrDstOff = dn * dll + dm * nchannel;

        final int[] buffd = new int[Math.max(wid, 1)];

        // k with margin: k0..k6 loaded beyond the kernel for kw < 7 (never
        // consumed), C-defined read inside k_locl.
        final int[] k = new int[m * n + MAX_KER];
        for (int i = 0; i < m * n; i++) {
            k[i] = kernel[i] >> shift1;
        }

        for (int c = 0; c < nchannel; c++) {
            if ((cmask & (1 << (nchannel - 1 - c))) == 0) continue;

            int sl = c;
            int dl = adrDstOff + c;

            for (int i = 0; i < wid; i++) buffd[i] = 0;

            for (int j = 0; j < hgt; j++) {
                int pk = 0;
                int i = 0;

                for (int l = 0; l < n; l++) {
                    final int sp0base = sl + l * sll;

                    for (int off = 0; off < m;) {
                        int sp = sp0base + off * chan1;
                        int dp = dl;

                        int kw = m - off;

                        if (kw > 2 * MAX_KER) kw = MAX_KER;
                        else if (kw > MAX_KER) kw = kw / 2;
                        off += kw;

                        int p2 = u8(adr_src, sp);
                        int p3 = u8(adr_src, sp + chan1);
                        int p4 = u8(adr_src, sp + chan2);
                        int p5 = u8(adr_src, sp + chan2 + chan1);
                        int p6 = u8(adr_src, sp + chan2 + chan2);
                        int p7 = u8(adr_src, sp + 5 * chan1);

                        final int k0 = k[pk];
                        final int k1 = k[pk + 1];
                        final int k2 = k[pk + 2];
                        final int k3 = k[pk + 3];
                        final int k4 = k[pk + 4];
                        final int k5 = k[pk + 5];
                        final int k6 = k[pk + 6];
                        pk += kw;

                        sp += (kw - 1) * chan1;

                        final boolean accumulate = (l < (n - 1) || off < m);
                        int p0, p1;
                        int d0, d1;

                        if (kw == 7) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5; p4 = p6; p5 = p7;
                                    p6 = u8(adr_src, sp);
                                    p7 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4 + p5*k5 + p6*k6;
                                    buffd[i + 1] += p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4 + p6*k5 + p7*k6;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5; p4 = p6; p5 = p7;
                                    p6 = u8(adr_src, sp);
                                    p7 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4 + p5*k5 + p6*k6 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4 + p6*k5 + p7*k6 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else if (kw == 6) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5; p4 = p6;
                                    p5 = u8(adr_src, sp);
                                    p6 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4 + p5*k5;
                                    buffd[i + 1] += p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4 + p6*k5;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5; p4 = p6;
                                    p5 = u8(adr_src, sp);
                                    p6 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4 + p5*k5 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4 + p6*k5 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else if (kw == 5) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5;
                                    p4 = u8(adr_src, sp);
                                    p5 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4;
                                    buffd[i + 1] += p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4; p3 = p5;
                                    p4 = u8(adr_src, sp);
                                    p5 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + p2*k2 + p3*k3 + p4*k4 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + p3*k2 + p4*k3 + p5*k4 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else if (kw == 4) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4;
                                    p3 = u8(adr_src, sp);
                                    p4 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1 + p2*k2 + p3*k3;
                                    buffd[i + 1] += p1*k0 + p2*k1 + p3*k2 + p4*k3;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3; p2 = p4;
                                    p3 = u8(adr_src, sp);
                                    p4 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + p2*k2 + p3*k3 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + p3*k2 + p4*k3 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else if (kw == 3) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3;
                                    p2 = u8(adr_src, sp);
                                    p3 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1 + p2*k2;
                                    buffd[i + 1] += p1*k0 + p2*k1 + p3*k2;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2; p1 = p3;
                                    p2 = u8(adr_src, sp);
                                    p3 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + p2*k2 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + p3*k2 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else if (kw == 2) {
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2;
                                    p1 = u8(adr_src, sp);
                                    p2 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0 + p1*k1;
                                    buffd[i + 1] += p1*k0 + p2*k1;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = p2;
                                    p1 = u8(adr_src, sp);
                                    p2 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + p1*k1 + buffd[i];
                                    d1 = p1*k0 + p2*k1 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        } else { /* kw == 1 */
                            if (accumulate) {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = u8(adr_src, sp);
                                    p1 = u8(adr_src, sp + chan1);
                                    buffd[i]     += p0*k0;
                                    buffd[i + 1] += p1*k0;
                                    sp += chan2;
                                }
                            } else {
                                for (i = 0; i <= (wid - 2); i += 2) {
                                    p0 = u8(adr_src, sp);
                                    p1 = u8(adr_src, sp + chan1);
                                    d0 = p0*k0 + buffd[i];
                                    d1 = p1*k0 + buffd[i + 1];
                                    storeRes(adr_dst, dp, d0, shift2);
                                    storeRes(adr_dst, dp + chan1, d1, shift2);
                                    buffd[i] = 0;
                                    buffd[i + 1] = 0;
                                    sp += chan2;
                                    dp += chan2;
                                }
                            }
                        }
                    }
                }

                /* last pixels */
                for (; i < wid; i++) {
                    int pk2 = 0, s = 0;

                    for (int l = 0; l < n; l++) {
                        int sp = sl + l * sll + i * chan1;

                        for (int x = 0; x < m; x++) {
                            s += u8(adr_src, sp) * k[pk2];
                            sp += chan1;
                            pk2++;
                        }
                    }

                    // The C dp ended the even pass at dl + i*chan1 (i = wid-wid%2)
                    // and advances by chan1 per remaining pixel: offset i*chan1.
                    storeRes(adr_dst, dl + i * chan1, s, shift2);
                }

                sl += sll;
                dl += dll;
            }
        }
    }

    /** STORE_RES (x86 integer): x >>= shift2; CLAMP_STORE u8. */
    private static void storeRes(byte[] plane, int idx, int x, int shift2) {
        x >>= shift2;
        if ((x & 0xffffff00) != 0) {
            if (x < 0)
                plane[idx] = 0;
            else
                plane[idx] = (byte) 255;
        } else {
            plane[idx] = (byte) x;
        }
    }

    private static int u8(byte[] plane, int idx) {
        return plane[idx] & 0xff;
    }

    /** mlib_ImageConvCopyEdge (mlib_c_ImageConvCopyEdge.c), MLIB_BYTE. */
    private static void convCopyEdge(byte[] pdst, byte[] psrc, int img_width, int img_height,
                                     int dx_l, int dx_r, int dy_t, int dy_b, int cmask) {
        if (dx_l + dx_r > img_width) { dx_l = img_width; dx_r = 0; }
        if (dy_t + dy_b > img_height) { dy_t = img_height; dy_b = 0; }

        final int chan = 4;
        final int stride = img_width * chan;

        int testchan = 1;
        for (int l = chan - 1; l >= 0; l--) {
            if ((cmask & testchan) == 0) {
                testchan <<= 1;
                continue;
            }
            testchan <<= 1;
            for (int j = 0; j < dx_l; j++)
                for (int i = dy_t; i < (img_height - dy_b); i++)
                    pdst[i * stride + l + j * chan] = psrc[i * stride + l + j * chan];
            for (int j = 0; j < dx_r; j++)
                for (int i = dy_t; i < (img_height - dy_b); i++)
                    pdst[i * stride + l + (img_width - 1 - j) * chan] =
                            psrc[i * stride + l + (img_width - 1 - j) * chan];
            for (int i = 0; i < dy_t; i++)
                for (int j = 0; j < img_width; j++)
                    pdst[i * stride + l + j * chan] = psrc[i * stride + l + j * chan];
            for (int i = 0; i < dy_b; i++)
                for (int j = 0; j < img_width; j++)
                    pdst[(img_height - 1 - i) * stride + l + j * chan] =
                            psrc[(img_height - 1 - i) * stride + l + j * chan];
        }
    }

    /** mlib_ImageConvClearEdge (same EDGES structure, value 0). */
    private static void convZeroEdge(byte[] pdst, int img_width, int img_height,
                                     int dx_l, int dx_r, int dy_t, int dy_b, int cmask) {
        if (dx_l + dx_r > img_width) { dx_l = img_width; dx_r = 0; }
        if (dy_t + dy_b > img_height) { dy_t = img_height; dy_b = 0; }

        final int chan = 4;
        final int stride = img_width * chan;

        int testchan = 1;
        for (int l = chan - 1; l >= 0; l--) {
            if ((cmask & testchan) == 0) {
                testchan <<= 1;
                continue;
            }
            testchan <<= 1;
            for (int j = 0; j < dx_l; j++)
                for (int i = dy_t; i < (img_height - dy_b); i++)
                    pdst[i * stride + l + j * chan] = 0;
            for (int j = 0; j < dx_r; j++)
                for (int i = dy_t; i < (img_height - dy_b); i++)
                    pdst[i * stride + l + (img_width - 1 - j) * chan] = 0;
            for (int i = 0; i < dy_t; i++)
                for (int j = 0; j < img_width; j++)
                    pdst[i * stride + l + j * chan] = 0;
            for (int i = 0; i < dy_b; i++)
                for (int j = 0; j < img_width; j++)
                    pdst[(img_height - 1 - i) * stride + l + j * chan] = 0;
        }
    }

    /** int[] ARGB -> 4-channel u8 plane (channel c = byte lane 8c..8c+7),
     *  8-pixel margin for the prefetch (see header). */
    private static byte[] toPlane(int[] px, int w, int h) {
        final byte[] b = new byte[w * h * 4 + 8 * 4];
        for (int i = 0; i < w * h; i++) {
            final int p = px[i];
            b[4 * i]     = (byte) p;
            b[4 * i + 1] = (byte) (p >>> 8);
            b[4 * i + 2] = (byte) (p >>> 16);
            b[4 * i + 3] = (byte) (p >>> 24);
        }
        return b;
    }

    private static void fromPlane(byte[] b, int[] px, int w, int h) {
        for (int i = 0; i < w * h; i++) {
            px[i] = (b[4 * i] & 0xff)
                    | ((b[4 * i + 1] & 0xff) << 8)
                    | ((b[4 * i + 2] & 0xff) << 16)
                    | ((b[4 * i + 3] & 0xff) << 24);
        }
    }
}
