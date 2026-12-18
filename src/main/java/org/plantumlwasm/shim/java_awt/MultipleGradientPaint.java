// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/MultipleGradientPaint.java sha256:ddad1ee8e0c58329 [nodiff: parts ported]
// PROVENANCE: home-grown shim (java.awt.MultipleGradientPaint API, minimal
// surface). Category: GLUE. 1.2026.6: DriverRectangleG2d builds a
// LinearGradientPaint (multi-stop, HColorLinearGradient) - this class carries
// the CycleMethod enum and the shared data (same pattern as the GradientPaint
// shim: java.awt.Color handled by the classlib). The byte-exact raster
// rendering of multi-stop gradients is only ported if the PNG corpus
// exercises it (see RasterGraphics2D).
/*
 * Copyright (c) 2006, 2011, Oracle and/or its affiliates. All rights reserved.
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
package org.plantumlwasm.shim.java_awt;

// implements java.awt.Paint (like the real java.awt.MultipleGradientPaint) so
// the shim's vtable matches the one expected by code compiled against the
// real JDK (otherwise out-of-bounds virtual dispatch = wasm trap; see
// GradientPaint).
public abstract class MultipleGradientPaint implements java.awt.Paint {

    public enum CycleMethod { NO_CYCLE, REFLECT, REPEAT }

    final float[] fractions;
    final java.awt.Color[] colors;
    final CycleMethod cycleMethod;

    MultipleGradientPaint(float[] fractions, java.awt.Color[] colors, CycleMethod cycleMethod) {
        // VERBATIM normalization of the java.awt.MultipleGradientPaint ctor
        // (openjdk/jdk25u@jdk-25.0.5-ga): if the first fraction != 0 or the
        // last != 1, a stop is INSERTED with the extreme color replicated.
        // The getters (hence the createContext routing + the render context)
        // see the normalized values, like on the CLI.
        boolean fixFirst = false;
        boolean fixLast = false;
        int len = fractions.length;
        int off = 0;
        if (fractions[0] != 0f) {
            fixFirst = true;
            len++;
            off++;
        }
        if (fractions[fractions.length - 1] != 1f) {
            fixLast = true;
            len++;
        }
        this.fractions = new float[len];
        System.arraycopy(fractions, 0, this.fractions, off, fractions.length);
        this.colors = new java.awt.Color[len];
        System.arraycopy(colors, 0, this.colors, off, colors.length);
        if (fixFirst) {
            this.fractions[0] = 0f;
            this.colors[0] = colors[0];
        }
        if (fixLast) {
            this.fractions[len - 1] = 1f;
            this.colors[len - 1] = colors[colors.length - 1];
        }
        this.cycleMethod = cycleMethod;
    }

    public final float[] getFractions() { return fractions.clone(); }
    public final java.awt.Color[] getColors() { return colors.clone(); }
    public final CycleMethod getCycleMethod() { return cycleMethod; }
    public int getTransparency() { return 3; /* TRANSLUCENT */ }

    // Required by java.awt.Paint (vtable alignment). Never called.
    public java.awt.PaintContext createContext(java.awt.image.ColorModel cm,
            java.awt.Rectangle deviceBounds, java.awt.geom.Rectangle2D userBounds,
            java.awt.geom.AffineTransform xform, java.awt.RenderingHints hints) {
        return null;
    }
}
