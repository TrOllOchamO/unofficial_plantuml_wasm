// PROVENANCE: PORT (facade) reproducing the path
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/marlin/DMarlinRenderingEngine.java sha256:005c27d2454e0aaf [nodiff: method extract]
// sun.java2d.marlin.DMarlinRenderingEngine.getAATileGenerator (OpenJDK 25
// jdk-25.0.5-ga) for PlantUML's PNG rendering: feeds the ported Marlin Renderer
// (ANALYTIC per-cell alpha coverage) and returns the per-pixel 8-bit alpha
// mask.
//
// Two entry points:
//   - fillMask(shape, at, windingRule, clip...): FILL. Normalizes the path
//     iterator (NormMode.ON_WITH_AA => NearestPixelCenter, floor(c)+0.5,
//     identical to MarlinStroke) then feed -> Renderer
//     (moveTo/lineTo/quadTo/curveTo/closePath).
//   - strokeMask(contour, clip...): DRAW. The FILLED OUTLINE is already
//     produced by MarlinStroke (byte-faithful Stroker+Dasher, already
//     NORMALIZED at the stroker's entry); it is fed DIRECTLY to the Renderer
//     (WIND_NON_ZERO), WITHOUT re-normalizing - exactly like the JDK, which
//     places the normalization at the stroker's entry and sends its output
//     as-is to the Renderer.
//
// The Renderer writes the quantized alpha byte into `mask` (byte[W*H],
// absolute coords) via MarlinCache.copyAARowNoRLE. The byte-exact blit
// (MaskFill) is done by RasterGraphics2D from that mask.
//
// Category: GLUE. See docs/formats.md (PNG), patches/MANIFEST.md.
/*
 * Copyright (c) 2007, 2022, Oracle and/or its affiliates. All rights reserved.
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

import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;

public final class MarlinRasterizer {

    private static final double UPPER_BND = Float.MAX_VALUE / 2.0d;
    private static final double LOWER_BND = -UPPER_BND;

    private MarlinRasterizer() {}

    /**
     * Rasterizes the fill of `pi` (already in DEVICE coordinates) into
     * Marlin analytic alpha coverage, written into `mask` (byte[W*H],
     * absolute image coords). Rendering bounds = [0;W) x [0;H) (full-frame
     * clip; the rectangular clip is applied by RasterGraphics2D at the
     * blit).
     *
     * @param pi          device path iterator (NOT normalized)
     * @param windingRule PathIterator.WIND_*
     * @param mask        target mask (zero-initialized)
     * @param W,H         image dimensions
     * @param normalize   true => NearestPixelCenter (fill); false => raw
     *                    (stroke, already normalized upstream)
     * @return true if anything was rendered
     */
    public static boolean rasterize(final PathIterator pi, final int windingRule,
                                    final byte[] mask, final int W, final int H,
                                    final boolean normalize)
    {
        return rasterize(pi, windingRule, mask, W, H, normalize, null);
    }

    /**
     * Variant returning the touched pixel BBox in `bbox` (int[4] =
     * {x0, y0, x1, y1}, x1/y1 exclusive), so the caller only blits/clears
     * that region. If nothing is rendered, bbox is left unchanged.
     */
    public static boolean rasterize(final PathIterator pi, final int windingRule,
                                    final byte[] mask, final int W, final int H,
                                    final boolean normalize, final int[] bbox)
    {
        final RendererContext rdrCtx = RendererContext.createContext();
        rdrCtx.stroking = normalize ? 0 : 1; // fill=0, stroke=1 (blkflags heuristic, inert)

        final MarlinCache cache = rdrCtx.cache;
        cache.setMask(mask, W, H);

        final int wr = (windingRule == PathIterator.WIND_EVEN_ODD)
                       ? MarlinConst.WIND_EVEN_ODD : MarlinConst.WIND_NON_ZERO;

        final Renderer r = rdrCtx.renderer.init(0, 0, W, H, wr);

        if (normalize) {
            feedNormalized(pi, r);
        } else {
            feedRaw(pi, r);
        }

        boolean rendered = false;
        if (r.endRendering()) {
            r.renderAllTiles();
            if (bbox != null) {
                bbox[0] = cache.bboxX0;
                bbox[1] = cache.bboxY0orig;
                bbox[2] = cache.bboxX1;
                bbox[3] = cache.bboxY1;
            }
            rendered = true;
        }
        r.dispose();
        rdrCtx.dispose();
        return rendered;
    }

    /**
     * PARALLELOGRAM fast-path - reproduces byte-for-byte
     * sun.java2d.marlin.DMarlinRenderingEngine.getAATileGenerator(double x,
     * y, dx1, dy1, dx2, dy2, lw1, lw2, clip, bbox) (OpenJDK 25, jdk-25.0.5-ga),
     * the NON-Marlin-path analytic path taken by SunGraphics2D when the AA
     * pipe (PixelToParallelogramConverter) intercepts g.fill(Rectangle2D) /
     * g.draw(Rectangle2D). This fast-path differs from Marlin by 1 LSB on box
     * edges. Reproduced here.
     *
     * <p>For a FILL (lw1==lw2==0): a single quadrilateral
     * (x,y)->(x+dx1,y+dy1)->(x+dx1+dx2,y+dy1+dy2)->(x+dx2,y+dy2), closePath,
     * WIND_EVEN_ODD. For a DRAW (lw1,lw2>0): OUTER parallelogram + (if the
     * inner hole remains) INNER parallelogram, in EVEN_ODD => ring.
     *
     * @param px,py,dx1,dy1,dx2,dy2 the device parallelogram (already transformed)
     * @param lw1,lw2 normalized stroke half-widths (0 => fill)
     */
    public static boolean rasterizePgram(double px, double py,
                                         double dx1, double dy1,
                                         double dx2, double dy2,
                                         double lw1, double lw2,
                                         final byte[] mask, final int W, final int H,
                                         final int[] bbox)
    {
        final RendererContext rdrCtx = RendererContext.createContext();
        rdrCtx.stroking = (lw1 > 0.0d || lw2 > 0.0d) ? 1 : 0;
        final MarlinCache cache = rdrCtx.cache;
        cache.setMask(mask, W, H);

        double x = px, y = py;
        double ldx1, ldy1, ldx2, ldy2;
        boolean innerpgram = (lw1 > 0.0d && lw2 > 0.0d);

        if (innerpgram) {
            ldx1 = dx1 * lw1;
            ldy1 = dy1 * lw1;
            ldx2 = dx2 * lw2;
            ldy2 = dy2 * lw2;
            x -= (ldx1 + ldx2) / 2.0d;
            y -= (ldy1 + ldy2) / 2.0d;
            dx1 += ldx1;
            dy1 += ldy1;
            dx2 += ldx2;
            dy2 += ldy2;
            if (lw1 > 1.0d && lw2 > 1.0d) {
                // inner hole entirely consumed by the stroke
                innerpgram = false;
            }
        } else {
            ldx1 = ldy1 = ldx2 = ldy2 = 0.0d;
        }

        final Renderer r = rdrCtx.renderer.init(0, 0, W, H, MarlinConst.WIND_EVEN_ODD);

        r.moveTo(x, y);
        r.lineTo((x + dx1), (y + dy1));
        r.lineTo((x + dx1 + dx2), (y + dy1 + dy2));
        r.lineTo((x + dx2), (y + dy2));
        r.closePath();

        if (innerpgram) {
            x += ldx1 + ldx2;
            y += ldy1 + ldy2;
            dx1 -= 2.0d * ldx1;
            dy1 -= 2.0d * ldy1;
            dx2 -= 2.0d * ldx2;
            dy2 -= 2.0d * ldy2;
            r.moveTo(x, y);
            r.lineTo((x + dx1), (y + dy1));
            r.lineTo((x + dx1 + dx2), (y + dy1 + dy2));
            r.lineTo((x + dx2), (y + dy2));
            r.closePath();
        }
        r.pathDone();

        boolean rendered = false;
        if (r.endRendering()) {
            r.renderAllTiles();
            if (bbox != null) {
                bbox[0] = cache.bboxX0;
                bbox[1] = cache.bboxY0orig;
                bbox[2] = cache.bboxX1;
                bbox[3] = cache.bboxY1;
            }
            rendered = true;
        }
        r.dispose();
        rdrCtx.dispose();
        return rendered;
    }

    // --- raw feed (stroke outline already normalized) ---
    private static void feedRaw(final PathIterator pi, final Renderer r) {
        final double[] c = new double[6];
        for (; !pi.isDone(); pi.next()) {
            switch (pi.currentSegment(c)) {
                case PathIterator.SEG_MOVETO:  r.moveTo(c[0], c[1]); break;
                case PathIterator.SEG_LINETO:  r.lineTo(c[0], c[1]); break;
                case PathIterator.SEG_QUADTO:  r.quadTo(c[0], c[1], c[2], c[3]); break;
                case PathIterator.SEG_CUBICTO: r.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]); break;
                case PathIterator.SEG_CLOSE:   r.closePath(); break;
                default:
            }
        }
        r.pathDone();
    }

    // --- normalized feed (NormMode.ON_WITH_AA = NearestPixelCenter) + pathTo ---
    // Reproduces NormalizingPathIterator.NearestPixelCenter + DMarlinRenderingEngine.pathTo
    private static void feedNormalized(final PathIterator pi, final Renderer pc2d) {
        final double[] coords = new double[6];
        double curxAdj = 0, curyAdj = 0, movxAdj = 0, movyAdj = 0;
        boolean subpathStarted = false;

        for (; !pi.isDone(); pi.next()) {
            final int type = pi.currentSegment(coords);
            int lastCoord;
            switch (type) {
                case PathIterator.SEG_MOVETO:
                case PathIterator.SEG_LINETO: lastCoord = 0; break;
                case PathIterator.SEG_QUADTO: lastCoord = 2; break;
                case PathIterator.SEG_CUBICTO: lastCoord = 4; break;
                case PathIterator.SEG_CLOSE:
                    curxAdj = movxAdj; curyAdj = movyAdj;
                    pc2d.closePath();
                    continue;
                default:
                    throw new InternalError("Unrecognized curve type");
            }

            double coord, xAdjust, yAdjust;
            coord = coords[lastCoord];
            xAdjust = normCoord(coord);
            coords[lastCoord] = xAdjust;
            xAdjust -= coord;

            coord = coords[lastCoord + 1];
            yAdjust = normCoord(coord);
            coords[lastCoord + 1] = yAdjust;
            yAdjust -= coord;

            switch (type) {
                case PathIterator.SEG_MOVETO:
                    movxAdj = xAdjust; movyAdj = yAdjust;
                    break;
                case PathIterator.SEG_LINETO:
                    break;
                case PathIterator.SEG_QUADTO:
                    coords[0] += (curxAdj + xAdjust) / 2.0d;
                    coords[1] += (curyAdj + yAdjust) / 2.0d;
                    break;
                case PathIterator.SEG_CUBICTO:
                    coords[0] += curxAdj;
                    coords[1] += curyAdj;
                    coords[2] += xAdjust;
                    coords[3] += yAdjust;
                    break;
                default:
            }
            curxAdj = xAdjust; curyAdj = yAdjust;

            switch (type) {
                case PathIterator.SEG_MOVETO:
                    if (valid(coords, 0)) {
                        pc2d.moveTo(coords[0], coords[1]);
                        subpathStarted = true;
                    }
                    break;
                case PathIterator.SEG_LINETO:
                    if (valid(coords, 0)) {
                        if (subpathStarted) {
                            pc2d.lineTo(coords[0], coords[1]);
                        } else {
                            pc2d.moveTo(coords[0], coords[1]);
                            subpathStarted = true;
                        }
                    }
                    break;
                case PathIterator.SEG_QUADTO:
                    if (valid(coords, 2)) {
                        if (subpathStarted) {
                            if (valid(coords, 0)) {
                                pc2d.quadTo(coords[0], coords[1], coords[2], coords[3]);
                            } else {
                                pc2d.lineTo(coords[2], coords[3]);
                            }
                        } else {
                            pc2d.moveTo(coords[2], coords[3]);
                            subpathStarted = true;
                        }
                    }
                    break;
                case PathIterator.SEG_CUBICTO:
                    if (valid(coords, 4)) {
                        if (subpathStarted) {
                            if (valid(coords, 0) && valid(coords, 2)) {
                                pc2d.curveTo(coords[0], coords[1], coords[2], coords[3],
                                             coords[4], coords[5]);
                            } else {
                                pc2d.lineTo(coords[4], coords[5]);
                            }
                        } else {
                            pc2d.moveTo(coords[4], coords[5]);
                            subpathStarted = true;
                        }
                    }
                    break;
                default:
            }
        }
        pc2d.pathDone();
    }

    private static double normCoord(final double coord) {
        // NormMode.ON_WITH_AA => NearestPixelCenter: floor(c)+0.5
        return Math.floor(coord) + 0.5d;
    }

    private static boolean valid(final double[] c, final int o) {
        return c[o] < UPPER_BND && c[o] > LOWER_BND
            && c[o + 1] < UPPER_BND && c[o + 1] > LOWER_BND;
    }
}
