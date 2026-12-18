// PROVENANCE: VERBATIM port of the JDK's multi-stop linear gradient context.
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/MultipleGradientPaintContext.java
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/LinearGradientPaintContext.java
// Category: PORT (JDK). Inputs are primitives (points, fractions NORMALIZED by
// the MultipleGradientPaint ctor: 0/1 inserted with color replication, done by
// the caller); the user->device transform is inverted HERE like in the
// context's ctor (identity if non-invertible).
// NB: the LinearGradientPaint.createContext routing (2 normalized stops +
// cycle != REPEAT + SRGB space -> basic java.awt.GradientPaintContext) is
// reproduced by the CALLER (RasterGraphics2D -> GradientPaintCtx, already
// ported byte-exact); this class only serves the multi-stop/REPEAT/LINEAR_RGB
// path. VALIDATED standalone on the JVM vs the container JDK 25's
// LinearGradientPaint.createContext().getRaster(): 2916 random cases (2..6
// stops, 3 cycles, sRGB+LinearRGB, translate/scale/rotate transforms),
// 1,227,627 px, 0 diff.
/*
 * Copyright (c) 2006, 2018, Oracle and/or its affiliates. All rights reserved.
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

public final class LinearGradientPaintCtx {

    public static final int NO_CYCLE = 0, REFLECT = 1, REPEAT = 2;
    public static final int SRGB = 0, LINEAR_RGB = 1;

    private static final int GRADIENT_SIZE = 256;
    private static final int GRADIENT_SIZE_INDEX = GRADIENT_SIZE - 1;
    private static final int MAX_GRADIENT_ARRAY_SIZE = 5000;

    private static final int[] SRGBtoLinearRGB = new int[256];
    private static final int[] LinearRGBtoSRGB = new int[256];
    static {
        for (int k = 0; k < 256; k++) {
            SRGBtoLinearRGB[k] = convertSRGBtoLinearRGB(k);
            LinearRGBtoSRGB[k] = convertLinearRGBtoSRGB(k);
        }
    }

    private final int cycleMethod;
    private final int colorSpace;
    private final float a00, a10, a01, a11, a02, a12;
    private final float[] fractions;

    private float[] normalizedIntervals;
    private boolean isSimpleLookup;
    private int fastGradientArraySize;
    private int[] gradient;
    private int[][] gradients;
    private int transparencyTest;

    private final float dgdX, dgdY, gc;

    /** @param m user->device transform {m00, m10, m01, m11, m02, m12}
     *  @param argb packed sRGB colors (one per fraction, normalized) */
    public LinearGradientPaintCtx(double startx, double starty, double endx, double endy,
                                  float[] fractions, int[] argb,
                                  int cycleMethod, int colorSpace, double[] m) {
        // device->user inversion of the MultipleGradientPaintContext ctor
        // (AffineTransform.invert: analytic double formula, identity if det==0).
        double det = m[0] * m[3] - m[2] * m[1];
        double i00, i10, i01, i11, i02, i12;
        if (det == 0.0 || Double.isNaN(det) || Double.isInfinite(det)) {
            i00 = 1; i10 = 0; i01 = 0; i11 = 1; i02 = 0; i12 = 0;
        } else {
            i00 =  m[3] / det;
            i10 = -m[1] / det;
            i01 = -m[2] / det;
            i11 =  m[0] / det;
            i02 = (m[2] * m[5] - m[3] * m[4]) / det;
            i12 = (m[1] * m[4] - m[0] * m[5]) / det;
        }
        a00 = (float) i00;
        a10 = (float) i10;
        a01 = (float) i01;
        a11 = (float) i11;
        a02 = (float) i02;
        a12 = (float) i12;

        this.cycleMethod = cycleMethod;
        this.colorSpace = colorSpace;
        this.fractions = fractions;

        calculateLookupData(argb);

        float sx = (float) startx;
        float sy = (float) starty;
        float ex = (float) endx;
        float ey = (float) endy;

        float dx = ex - sx;
        float dy = ey - sy;
        float dSq = dx * dx + dy * dy;

        float constX = dx / dSq;
        float constY = dy / dSq;

        dgdX = a00 * constX + a10 * constY;
        dgdY = a01 * constX + a11 * constY;
        gc = (a02 - sx) * constX + (a12 - sy) * constY;
    }

    /** LinearGradientPaintContext.fillRaster verbatim. */
    public void fillRaster(int[] pixels, int off, int adjust,
                           int x, int y, int w, int h) {
        float g;
        int rowLimit = off + w;
        float initConst = (dgdX * x) + gc;
        for (int i = 0; i < h; i++) {
            g = initConst + dgdY * (y + i);
            while (off < rowLimit) {
                pixels[off++] = indexIntoGradientsArrays(g);
                g += dgdX;
            }
            off += adjust;
            rowLimit = off + w;
        }
    }

    private void calculateLookupData(int[] argbColors) {
        int[] normalizedColors;
        if (colorSpace == LINEAR_RGB) {
            normalizedColors = new int[argbColors.length];
            for (int i = 0; i < argbColors.length; i++) {
                int argb = argbColors[i];
                int a = argb >>> 24;
                int r = SRGBtoLinearRGB[(argb >> 16) & 0xff];
                int g = SRGBtoLinearRGB[(argb >> 8) & 0xff];
                int b = SRGBtoLinearRGB[(argb) & 0xff];
                normalizedColors[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        } else {
            normalizedColors = argbColors;
        }

        normalizedIntervals = new float[fractions.length - 1];
        for (int i = 0; i < normalizedIntervals.length; i++) {
            normalizedIntervals[i] = this.fractions[i + 1] - this.fractions[i];
        }

        transparencyTest = 0xff000000;
        gradients = new int[normalizedIntervals.length][];

        float Imin = 1;
        for (int i = 0; i < normalizedIntervals.length; i++) {
            Imin = (Imin > normalizedIntervals[i]) ? normalizedIntervals[i] : Imin;
        }

        int estimatedSize = 0;
        for (int i = 0; i < normalizedIntervals.length; i++) {
            estimatedSize += (normalizedIntervals[i] / Imin) * GRADIENT_SIZE;
        }

        if (estimatedSize > MAX_GRADIENT_ARRAY_SIZE) {
            calculateMultipleArrayGradient(normalizedColors);
        } else {
            calculateSingleArrayGradient(normalizedColors, Imin);
        }
        // (ColorModel choice omitted: our pixels are always packed ARGB)
    }

    private void calculateSingleArrayGradient(int[] colors, float Imin) {
        isSimpleLookup = true;
        int rgb1, rgb2;
        int gradientsTot = 1;

        for (int i = 0; i < gradients.length; i++) {
            int nGradients = (int) ((normalizedIntervals[i] / Imin) * 255f);
            gradientsTot += nGradients;
            gradients[i] = new int[nGradients];
            rgb1 = colors[i];
            rgb2 = colors[i + 1];
            interpolate(rgb1, rgb2, gradients[i]);
            transparencyTest &= rgb1;
            transparencyTest &= rgb2;
        }

        gradient = new int[gradientsTot];
        int curOffset = 0;
        for (int i = 0; i < gradients.length; i++) {
            System.arraycopy(gradients[i], 0, gradient, curOffset, gradients[i].length);
            curOffset += gradients[i].length;
        }
        gradient[gradient.length - 1] = colors[colors.length - 1];

        if (colorSpace == LINEAR_RGB) {
            for (int i = 0; i < gradient.length; i++) {
                gradient[i] = convertEntireColorLinearRGBtoSRGB(gradient[i]);
            }
        }

        fastGradientArraySize = gradient.length - 1;
    }

    private void calculateMultipleArrayGradient(int[] colors) {
        isSimpleLookup = false;
        int rgb1, rgb2;
        for (int i = 0; i < gradients.length; i++) {
            gradients[i] = new int[GRADIENT_SIZE];
            rgb1 = colors[i];
            rgb2 = colors[i + 1];
            interpolate(rgb1, rgb2, gradients[i]);
            transparencyTest &= rgb1;
            transparencyTest &= rgb2;
        }
        if (colorSpace == LINEAR_RGB) {
            for (int j = 0; j < gradients.length; j++) {
                for (int i = 0; i < gradients[j].length; i++) {
                    gradients[j][i] = convertEntireColorLinearRGBtoSRGB(gradients[j][i]);
                }
            }
        }
    }

    private void interpolate(int rgb1, int rgb2, int[] output) {
        int a1, r1, g1, b1, da, dr, dg, db;
        float stepSize = 1.0f / output.length;

        a1 = (rgb1 >> 24) & 0xff;
        r1 = (rgb1 >> 16) & 0xff;
        g1 = (rgb1 >> 8) & 0xff;
        b1 = (rgb1) & 0xff;

        da = ((rgb2 >> 24) & 0xff) - a1;
        dr = ((rgb2 >> 16) & 0xff) - r1;
        dg = ((rgb2 >> 8) & 0xff) - g1;
        db = ((rgb2) & 0xff) - b1;

        for (int i = 0; i < output.length; i++) {
            output[i] =
                (((int) ((a1 + i * da * stepSize) + 0.5) << 24)) |
                (((int) ((r1 + i * dr * stepSize) + 0.5) << 16)) |
                (((int) ((g1 + i * dg * stepSize) + 0.5) << 8)) |
                (((int) ((b1 + i * db * stepSize) + 0.5)));
        }
    }

    private int convertEntireColorLinearRGBtoSRGB(int rgb) {
        int a1, r1, g1, b1;
        a1 = (rgb >> 24) & 0xff;
        r1 = (rgb >> 16) & 0xff;
        g1 = (rgb >> 8) & 0xff;
        b1 = (rgb) & 0xff;
        r1 = LinearRGBtoSRGB[r1];
        g1 = LinearRGBtoSRGB[g1];
        b1 = LinearRGBtoSRGB[b1];
        return ((a1 << 24) | (r1 << 16) | (g1 << 8) | (b1));
    }

    public int indexIntoGradientsArrays(float position) {
        if (cycleMethod == NO_CYCLE) {
            if (position > 1) {
                position = 1;
            } else if (position < 0) {
                position = 0;
            }
        } else if (cycleMethod == REPEAT) {
            position = position - (int) position;
            if (position < 0) {
                position = position + 1;
            }
        } else { // REFLECT
            if (position < 0) {
                position = -position;
            }
            int part = (int) position;
            position = position - part;
            if ((part & 1) == 1) {
                position = 1 - position;
            }
        }

        if (isSimpleLookup) {
            return gradient[(int) (position * fastGradientArraySize)];
        } else {
            for (int i = 0; i < gradients.length; i++) {
                if (position < fractions[i + 1]) {
                    float delta = position - fractions[i];
                    int index = (int) ((delta / normalizedIntervals[i]) * (GRADIENT_SIZE_INDEX));
                    return gradients[i][index];
                }
            }
        }
        return gradients[gradients.length - 1][GRADIENT_SIZE_INDEX];
    }

    /** blendCovMask's tiled cadence: g at the origin (px,py), then += dgdX(). */
    public float gAt(int px, int py) {
        return dgdX * px + gc + dgdY * py;
    }

    public float dgdX() {
        return dgdX;
    }

    private static int convertSRGBtoLinearRGB(int color) {
        float input, output;
        input = color / 255.0f;
        if (input <= 0.04045f) {
            output = input / 12.92f;
        } else {
            output = (float) Math.pow((input + 0.055) / 1.055, 2.4);
        }
        return Math.round(output * 255.0f);
    }

    private static int convertLinearRGBtoSRGB(int color) {
        float input, output;
        input = color / 255.0f;
        if (input <= 0.0031308) {
            output = input * 12.92f;
        } else {
            output = (1.055f * ((float) Math.pow(input, (1.0 / 2.4)))) - 0.055f;
        }
        return Math.round(output * 255.0f);
    }
}
