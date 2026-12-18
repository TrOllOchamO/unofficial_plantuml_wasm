// PROVENANCE: PORT (facade) reproducing sun.java2d.marlin.DMarlinRenderingEngine
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/marlin/DMarlinRenderingEngine.java sha256:005c27d2454e0aaf [nodiff: method extract]
// .strokeTo (OpenJDK 25 jdk-25.0.5-ga, lines 235-566) for the REDUCED CASE
// exercised by PlantUML's PNG rendering:
//   - orthogonal transform (PNG scale) => strokerat == null, identity
//     deltaTransform; the width (and the dash pattern, and the phase) are
//     multiplied by scale = sqrt(a^2+c^2); the `at` transform is applied
//     directly by `src.getPathIterator(at)`;
//   - GENERAL transform (shear / non-uniform rotation) => strokerat = at,
//     upstream's delta / inverse-delta consumer wrappers (verbatim);
//   - AA ON + STROKE_NORMALIZE (SunGraphics2D default) => NormMode.ON_WITH_AA
//     => NormalizingPathIterator.NearestPixelCenter (round to the pixel
//     center, floor(c)+0.5) - the JDK's AA mode, verified byte-for-byte vs
//     sun.java2d.marlin.DMarlinRenderingEngine;
//   - doClip = false (clipping is done by our downstream rasterizer) => no
//     ClosedPathDetector;
//   - USE_SIMPLIFIER / USE_PATH_SIMPLIFIER = false (defaults) => neither
//     CollinearSimplifier nor PathSimplifier.
// The effective pipeline is therefore:
//   src.getPathIterator(at) -> NearestPixelQuarter -> pathToLoop -> [Dasher if
//   dash] -> Stroker -> sink (builds the filled outline in
//   java.awt.geom.Path2D).
// The produced outline is then rasterized by RasterGraphics2D (AA coverage).
// Category: GLUE. See patches/MANIFEST.md (marlin-stroker-dasher-port),
// docs/formats.md (PNG).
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
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;

public final class MarlinStroke {

    // coordinate validity bounds (DMarlinRenderingEngine.LOWER/UPPER_BND)
    private static final double UPPER_BND = Float.MAX_VALUE / 2.0d;
    private static final double LOWER_BND = -UPPER_BND;

    // current normalization mode (single-threaded under WASI): false =
    // NearestPixelCenter (AA), true = NearestPixelQuarter (non-AA). Set by
    // stroke(...) at the start of each call.
    private static boolean normQuarter = false;

    private MarlinStroke() {}

    /**
     * Widens `src` (transformed by `at`) according to the stroke attributes
     * and returns the FILLED OUTLINE in device coordinates (NON_ZERO
     * winding). Reproduces Marlin for the reduced case described in the file
     * header.
     *
     * @param src        shape to widen (user coordinates)
     * @param at         device transform (PNG scale), may be null/identity
     * @param width      stroke width in USER space
     * @param cap        BasicStroke.CAP_*
     * @param join       BasicStroke.JOIN_*
     * @param miterlimit miter limit
     * @param dashes     dash pattern (user space) or null
     * @param dashphase  dash phase (user space)
     * @return the filled outline (Path2D, NON_ZERO) in device coordinates
     */
    public static Path2D.Double stroke(final java.awt.Shape src,
                                       final AffineTransform at,
                                       double width,
                                       final int cap,
                                       final int join,
                                       final double miterlimit,
                                       float[] dashes,
                                       double dashphase)
    {
        return stroke(src, at, width, cap, join, miterlimit, dashes, dashphase, false);
    }

    /**
     * Variant with a choice of normalization mode at the stroker's ENTRY:
     * <ul>
     *   <li>{@code quarterPixel == false}: NormMode.ON_WITH_AA =>
     *       NearestPixelCenter (floor(c)+0.5) - the default AA path
     *       (byte-verified);</li>
     *   <li>{@code quarterPixel == true}: NormMode.ON_NO_AA =>
     *       NearestPixelQuarter (floor(c+0.25)+0.25) - the JDK's NON-AA
     *       path, taken when {@code KEY_ANTIALIASING == VALUE_ANTIALIAS_OFF}
     *       (see delay `...`, ComponentRoseDelayLine sets ANTI_ALIASING_OFF,
     *       decompiled).</li>
     * </ul>
     */
    public static Path2D.Double stroke(final java.awt.Shape src,
                                       final AffineTransform at,
                                       double width,
                                       final int cap,
                                       final int join,
                                       final double miterlimit,
                                       float[] dashes,
                                       double dashphase,
                                       final boolean quarterPixel)
    {
        normQuarter = quarterPixel;
        final RendererContext rdrCtx = RendererContext.createContext();
        // The outline is drawn, as in getAATileGenerator, where Renderer.init
        // sets it before strokeTo: the Stroker keeps its join limits, which
        // createStrokedShape (doRender false) disables.
        rdrCtx.doRender = true;
        final Path2DConsumer sink = new Path2DConsumer();

        // Transform handling, VERBATIM DMarlinRenderingEngine.strokeTo
        // (openjdk/jdk25u@jdk-25.0.5-ga): a constant multiple of an orthogonal
        // transform (the PNG case = pure scale) keeps strokerat == null and
        // multiplies width/dash/phase by the scale; any OTHER transform
        // (shear / non-uniform rotation) sets strokerat = at and the
        // stroking pipeline is wrapped by deltaTransformConsumer /
        // inverseDeltaTransformConsumer (the old port fell back to scale=1
        // without the wrappers - a non-upstream approximation).
        AffineTransform applyAt = (at != null && !at.isIdentity()) ? at : null;
        AffineTransform strokerat = null;

        int dashLen = -1;
        double[] dashesD = null;
        if (dashes != null && dashes.length > 0) {
            dashLen = dashes.length;
            dashesD = rdrCtx.dasher.copyDashArray(dashes);
        }

        if (applyAt != null) {
            final double a = applyAt.getScaleX();
            final double b = applyAt.getShearX();
            final double c = applyAt.getShearY();
            final double d = applyAt.getScaleY();
            final double det = a * d - c * b;
            if (Math.abs(det) <= (2.0d * Double.MIN_VALUE)) {
                sink.moveTo(0.0d, 0.0d);
                sink.pathDone();
                return sink.path;
            }
            if (nearZero(a * b + c * d) && nearZero(a * a + c * c - (b * b + d * d))) {
                final double scale = Math.sqrt(a * a + c * c);
                if (dashesD != null) {
                    for (int i = 0; i < dashLen; i++) {
                        dashesD[i] *= scale;
                    }
                    dashphase *= scale;
                }
                width *= scale;
                // by now strokerat == null: input paths get the full
                // transform, output paths are untouched.
            } else {
                strokerat = applyAt;
                // input paths get the full transform, then the inverse of
                // the non-translation part; the stroker works in user-like
                // space and its output gets the non-translation part back.
            }
        }

        final TransformingPathConsumer2D transformerPC2D = rdrCtx.transformerPC2D;

        // deltaTransformConsumer may adjust the clip rectangle (doClip=false here):
        DPathConsumer2D pc2d = transformerPC2D.deltaTransformConsumer(sink, strokerat);

        pc2d = rdrCtx.stroker.init(pc2d, width, cap, join,
                miterlimit, (dashesD == null));

        // Curve monotonizer (device width):
        rdrCtx.monotonizer.init(width);

        if (dashesD != null) {
            pc2d = rdrCtx.dasher.init(pc2d, dashesD, dashLen, dashphase, true);
        }
        pc2d = transformerPC2D.inverseDeltaTransformConsumer(pc2d, strokerat);

        // NormalizingPathIterator.NearestPixelQuarter (AA) over src.getPathIterator(at)
        final PathIterator pi = src.getPathIterator(applyAt);
        feed(pi, pc2d);

        rdrCtx.dispose();
        return sink.path;
    }

    // Debug (WasmDiff/Probes differential harness): returns the DASHED path
    // alone (Dasher -> sink), WITHOUT the stroker, to isolate the Dasher
    // stage from the Stroker stage.
    public static Path2D.Double dashOnly(final java.awt.Shape src,
                                         final float[] dashes, final double dashphase) {
        final RendererContext rdrCtx = RendererContext.createContext();
        final Path2DConsumer sink = new Path2DConsumer();
        final double[] dashesD = rdrCtx.dasher.copyDashArray(dashes);
        final DPathConsumer2D pc2d = rdrCtx.dasher.init(sink, dashesD, dashes.length, dashphase, true);
        feed(src.getPathIterator(null), pc2d);
        rdrCtx.dispose();
        return sink.path;
    }

    private static boolean nearZero(final double num) {
        // DMarlinRenderingEngine.nearZero: 2 ulps of num
        return Math.abs(num) < 2.0d * Math.ulp(num);
    }

    // ---- NearestPixelQuarter + pathToLoop (DMarlinRenderingEngine) ----

    private static void feed(final PathIterator pi, final DPathConsumer2D pc2d) {
        final double[] coords = new double[6];
        // normalization state (NormalizingPathIterator):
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

            // normalize endpoint (NearestPixelQuarter)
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

            // pathToLoop: emission + validity filter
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
        // NormMode.ON_WITH_AA => NearestPixelCenter: floor(c)+0.5 (AA path).
        // NormMode.ON_NO_AA => NearestPixelQuarter: floor(c+0.25)+0.25 (the
        // JDK's non-AA path, DMarlinRenderingEngine.NearestPixelQuarter:722).
        return normQuarter ? Math.floor(coord + 0.25d) + 0.25d
                           : Math.floor(coord) + 0.5d;
    }

    private static boolean valid(final double[] c, final int o) {
        return c[o] < UPPER_BND && c[o] > LOWER_BND
            && c[o + 1] < UPPER_BND && c[o + 1] > LOWER_BND;
    }

    // sink: builds the filled outline as a Path2D (device coords)
    private static final class Path2DConsumer implements DPathConsumer2D {
        final Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);

        @Override public void moveTo(double x, double y) { path.moveTo(x, y); }
        @Override public void lineTo(double x, double y) { path.lineTo(x, y); }
        @Override public void quadTo(double x1, double y1, double x2, double y2) {
            path.quadTo(x1, y1, x2, y2);
        }
        @Override public void curveTo(double x1, double y1, double x2, double y2,
                                      double x3, double y3) {
            path.curveTo(x1, y1, x2, y2, x3, y3);
        }
        @Override public void closePath() { path.closePath(); }
        @Override public void pathDone() {}
        @Override public long getNativeConsumer() { return 0L; }
    }
}
