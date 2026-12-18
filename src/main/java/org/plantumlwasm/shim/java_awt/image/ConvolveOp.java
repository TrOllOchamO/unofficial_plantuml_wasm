// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/image/ConvolveOp.java sha256:0367d938d0a37796 [nodiff: parts ported]
// PROVENANCE: linking shim for java.awt.image.ConvolveOp, backed by the
// VERBATIM MlibConvMxN port (the JDK's native ImagingLib.filter path).
// Category: GLUE. Reached by ditaa (BitmapRenderer: 6x6 EDGE_NO_OP shadow
// blur, image -> destination, the rest of the render paints onto
// DESTINATION) and by DriverShadowedG2d (plantuml PNG shadow blur). The
// structure of filter follows java.awt.image.ConvolveOp.filter (jdk21):
// dst null -> compatible image, filtering through the mediaLib chain,
// failure -> exception (ImagingOpException on the JDK side, same crash
// domain). The high byte channel of a TYPE_INT_RGB differs from the JDK
// raster (setRGB forces FF instead of the convolved value), invisible:
// getRGB forces FF on both sides.
/*
 * Copyright (c) 1997, 2013, Oracle and/or its affiliates. All rights reserved.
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
package org.plantumlwasm.shim.java_awt.image;

import org.plantumlwasm.raster.MlibConvMxN;
import org.plantumlwasm.shim.java_awt.RenderingHints;

public class ConvolveOp {
    public static final int EDGE_ZERO_FILL = 0;
    public static final int EDGE_NO_OP = 1;

    private final Kernel kernel;
    private final int edgeHint;

    public ConvolveOp(Kernel kernel) {
        this.kernel = kernel;
        this.edgeHint = EDGE_ZERO_FILL;
    }

    public ConvolveOp(Kernel kernel, int edgeCondition, RenderingHints hints) {
        this.kernel = kernel;
        this.edgeHint = edgeCondition;
    }

    public final Kernel getKernel() { return kernel; }

    public final int getEdgeCondition() { return edgeHint; }

    public java.awt.image.BufferedImage filter(
            java.awt.image.BufferedImage src, java.awt.image.BufferedImage dst) {
        if (src == null)
            throw new NullPointerException("src image is null");
        if (src == dst)
            throw new IllegalArgumentException("src image cannot be the same as the dst image");
        if (dst == null)
            dst = new java.awt.image.BufferedImage(src.getWidth(), src.getHeight(), src.getType());

        final int w = src.getWidth();
        final int h = src.getHeight();
        final int[] spx = new int[w * h];
        final int[] dpx = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                spx[y * w + x] = src.getRGB(x, y);

        if (!MlibConvMxN.convolveBI(spx, dpx, w, h,
                kernel.getKernelData(null), kernel.getWidth(), kernel.getHeight(), edgeHint))
            throw new UnsupportedOperationException("Unable to convolve src image");

        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                dst.setRGB(x, y, dpx[y * w + x]);
        return dst;
    }
}
