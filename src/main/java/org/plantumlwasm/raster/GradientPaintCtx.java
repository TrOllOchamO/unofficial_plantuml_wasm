// PROVENANCE: verbatim port of OpenJDK java.awt.GradientPaintContext.
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga
//   src/java.desktop/share/classes/java/awt/GradientPaintContext.java
// Category: PORT.
//
// Reproduces the per-pixel computation of the ACYCLIC 2-color
// java.awt.GradientPaint fill the CLI (Java2D) applies: DriverRectangleG2d
// (getPaintGradient) builds `new GradientPaint(x1,y1,c1,x2,y2,c2)` (ctor without
// boolean => acyclic) and g2d.fill() derives a GradientPaintContext from it. The
// interpolation table (interp[257]) and the position->index mapping are ported
// word for word. The POSITION is reproduced at the JDK's cadence: rowrelAt() =
// DIRECT rowrel at the tile origin (getRaster), then the caller accumulates
// colrel += dx / rowrel += dy INSIDE the tile (clipFillRaster). The direct
// per-pixel computation (old colorAt) drifted by a few ULP and flipped the index
// (int)(colrel*256) on ~1px/500 (class-055/068 divergence).
// RasterGraphics2D.blendCovMask tiles 32x32 (like
// sun.java2d.pipe.AAShapePipe.renderTiles) and delegates rowrelAt/colorForColrel.
/*
 * Copyright (c) 1997, 2018, Oracle and/or its affiliates. All rights reserved.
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

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;

public final class GradientPaintCtx {

    private final int[] interp;   // 257 ARGB entries
    private final double x1, y1, dx, dy;
    private final boolean cyclic;

    public GradientPaintCtx(GradientPaint gp, AffineTransform xform) {
        Point2D p1 = gp.getPoint1();
        Point2D p2 = gp.getPoint2();
        Color c1 = gp.getColor1();
        Color c2 = gp.getColor2();
        boolean cyclic = gp.isCyclic(); // upstream getPaintGradient => acyclic

        // Proportional advance along the gradient for +1 device pixel in X/Y.
        Point2D xvec = new Point2D.Double(1, 0);
        Point2D yvec = new Point2D.Double(0, 1);
        try {
            AffineTransform inverse = xform.createInverse();
            inverse.deltaTransform(xvec, xvec);
            inverse.deltaTransform(yvec, yvec);
        } catch (NoninvertibleTransformException e) {
            xvec.setLocation(0, 0);
            yvec.setLocation(0, 0);
        }
        double udx = p2.getX() - p1.getX();
        double udy = p2.getY() - p1.getY();
        double ulenSq = udx * udx + udy * udy;
        double ldx, ldy;
        if (ulenSq <= Double.MIN_VALUE) {
            ldx = 0; ldy = 0;
        } else {
            ldx = (xvec.getX() * udx + xvec.getY() * udy) / ulenSq;
            ldy = (yvec.getX() * udx + yvec.getY() * udy) / ulenSq;
            if (cyclic) {
                ldx = ldx % 1.0; ldy = ldy % 1.0;
            } else if (ldx < 0) {
                Point2D p = p1; p1 = p2; p2 = p;
                Color c = c1; c1 = c2; c2 = c;
                ldx = -ldx; ldy = -ldy;
            }
        }
        Point2D dp1 = xform.transform(p1, null);
        this.x1 = dp1.getX();
        this.y1 = dp1.getY();
        this.dx = ldx;
        this.dy = ldy;
        this.cyclic = cyclic;

        int rgb1 = c1.getRGB();
        int rgb2 = c2.getRGB();
        int a1 = (rgb1 >> 24) & 0xff;
        int r1 = (rgb1 >> 16) & 0xff;
        int g1 = (rgb1 >> 8) & 0xff;
        int b1 = (rgb1) & 0xff;
        int da = ((rgb2 >> 24) & 0xff) - a1;
        int dr = ((rgb2 >> 16) & 0xff) - r1;
        int dg = ((rgb2 >> 8) & 0xff) - g1;
        int db = ((rgb2) & 0xff) - b1;
        interp = new int[257];
        for (int i = 0; i <= 256; i++) {
            float rel = i / 256.0f;
            interp[i] =
                (((int) (a1 + da * rel)) << 24) |
                (((int) (r1 + dr * rel)) << 16) |
                (((int) (g1 + dg * rel)) << 8) |
                (((int) (b1 + db * rel)));
        }
    }

    /** ARGB of device pixel (px, py), clipFillRaster semantics (acyclic). */
    public int colorAt(int px, int py) {
        double colrel = (px - x1) * dx + (py - y1) * dy;
        if (colrel <= 0.0) return interp[0];
        if (colrel < 1.0) return interp[(int) (colrel * 256)];
        return interp[256];
    }

    public double dx() { return dx; }

    public double dy() { return dy; }

    public boolean isCyclic() { return cyclic; }

    /**
     * DIRECT gradient position at a tile origin (x, y), like the
     * {@code rowrel = (x-x1)*dx + (y-y1)*dy} of GradientPaintContext.getRaster.
     * The caller then accumulates colrel += dx / rowrel += dy INSIDE the tile.
     */
    public double rowrelAt(int x, int y) {
        return (x - x1) * dx + (y - y1) * dy;
    }

    /**
     * ARGB for an ACCUMULATED colrel position (= the per-pixel body of
     * GradientPaintContext.clipFillRaster). Only to be used with a colrel
     * obtained by accumulation from rowrelAt (JDK cadence), never recomputed.
     */
    public int colorForColrel(double colrel) {
        if (colrel <= 0.0) return interp[0];
        if (colrel < 1.0) return interp[(int) (colrel * 256)];
        return interp[256];
    }
}
