// PROVENANCE: VERBATIM port of the JDK's NON-ANTIALIASED rasterizer
// (FILL and DRAW paths: fill(Shape)/draw(Shape) with a thin stroke, no
// antialiasing).
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/ProcessPath.c
//   (doFillPath, doDrawPath, ProcessPath, ProcessLine, ProcessQuad, ProcessCubic,
//    ProcessMonotonicQuad, ProcessMonotonicCubic, ProcessFirstMonotonicPartOfQuad,
//    ProcessFirstMonotonicPartOfCubic, DrawMonotonicQuad, DrawMonotonicCubic,
//    StoreFixedLine, ProcessFixedLine, endSubPath, stubEndSubPath, FillPolygon,
//    macros TESTANDCLIP/CLIPCLAMP/ADJUST/PROCESS_LINE/PROCESS_POINT/
//    SOLVEQUADINRANGE/LBUBBLE_SORT/INSERT_ACTIVE/DELETE_ACTIVE/FD_*)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/ProcessPath.h
//   (FWD_PREC, MDP_PREC, MDP_MULT, MDP_W_MASK, UPPER_BND)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/FillPath.c
//   (Java_sun_java2d_loops_FillPath_FillPath: dhnd.xMin/yMin/xMax/yMax = clip,
//    drawScanline: INCLUSIVE span [x0, x1] on row y)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/DrawPath.c
//   (Java_sun_java2d_loops_DrawPath_DrawPath: DrawHandler with
//    pDrawLine = processLine -> LineUtils_ProcessLine and
//    pDrawPixel = processPoint -> sets pixel (x, y) with no clip test,
//    bounds of the DrawHandler AND of LineUtils = rasInfo.bounds = the clip)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/LineUtils.h
//   (LineUtils_ProcessLine: horizontal/vertical branches [SETORDERED,
//    bounds clamp, half-open spans] and diagonal branch via
//    LineUtils_SetupBresenham; BUMP_* constants)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/DrawLine.c
//   (SETUP_BRESENHAM instantiated as jint [small 15-bit coordinates] and as
//    jlong with a double pre-clip [LineUtils_SetupBresenhamBig], outcode,
//    OverflowsSmall/OverflowsBig, BIG_MIN/BIG_MAX)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/LoopMacros.h
//   (DEFINE_SOLID_DRAWLINE: major/minor-step Bresenham loop,
//    InitBumps: BUMPMINOR += BUMPMAJOR)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/LoopPipe.java
//   (fill and draw [STROKE_THIN]: Path2D.Float construction -> FLOAT
//    coordinates, integer transX/transY choice vs general transform applied
//    in double then cast to float; drawLine: integer transX/transY added)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/pipe/ShapeSpanIterator.c
//   (pathData/segmentData, macros PDBOXPOINT/_ADJUST/ADJUST1/ADJUST2/ADJUST3/
//    HANDLEMOVETO/HANDLELINETO/HANDLEQUADTO/HANDLECUBICTO/HANDLECLOSE/
//    HANDLEENDPATH, appendSegment [fixed 16.16 DDA via FRACTTOJINT/
//    ERRSTEP_MAX, istart = ceil(v - 0.5f) at the first HPC],
//    subdivideLine/subdivideQuad/subdivideCubic + ptSegDistSq
//    [MAX_FLAT_SQ = 1.0, SUBDIVIDE_MAX = 10], sortSegmentsByLeadingY,
//    initSegmentTable, ShapeSINextSpan, ShapeSIGetPathBox)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/ShapeSpanIterator.java
//   (appendPath: setRule(pi.getWindingRule()) then PathIterator consumed
//    through currentSegment(float[6]) = double -> float cast coordinate by
//    coordinate after the transform is applied in double)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/Region.java
//   (clipRound = ceil(v - 0.5) in DOUBLE with saturation, dimAdd,
//    getIntersection(Rectangle2D), getInstance(box, si) -> appendSpan:
//    spans are re-clipped to the path's pathbox)
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/SunGraphics2D.java
//   (setClip -> usrClip = transformShape(sh) [Rectangle2D preserved under a
//    rectilinear transform, fixRectangleOrientation]; validateCompClip:
//    Rectangle2D -> devClip.getIntersection [clipRound], otherwise
//    ShapeSpanIterator from LoopPipe.getFillSSI + Region.getInstance(box, sr);
//    getFillSSI: adjust = BasicStroke stroke AND hint != STROKE_PURE, so
//    adjust is TRUE for the default hint [PlantUML never sets STROKE_PURE],
//    PROVEN by probe: vertical edge at x=4.6 -> pixel 4 by default
//    [snap floor(v+0.25)+0.25] and pixel 5 under STROKE_PURE [ceil(v-0.5)])
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/PixelToParallelogramConverter.java
//   (draw: g2d.draw(Shape) goes through the shapepipe = this converter,
//    PROVEN by probe [the native DrawPath called directly yields different
//    pixels for Line2D]; Line2D case -> drawGeneralLine: non-PURE hint +
//    STROKE_THIN + LoopPipe outrenderer => coordinates transformed in
//    DOUBLE then floor()ed to int and LoopPipe.drawLine [NOT doDrawPath];
//    any other Shape -> outpipe.draw = LoopPipe.draw)
// Category: PORT (JDK).
//
// JVM paths reproduced:
// - FILL: LoopPipe.fill -> native FillPath -> doFillPath -> ProcessPath
//   (fixed point 22.10, clip/clamp) -> StoreFixedLine (FillData) ->
//   FillPolygon (scanlines at pixel centers, bubble sort of the active
//   edges, half-open spans in fixed emitted inclusive in pixels).
// - DRAW (thin stroke, the DriverShadowedG2d case): LoopPipe.draw -> native
//   DrawPath -> doDrawPath -> ProcessPath -> ProcessFixedLine (endpoints
//   rounded to the sub-pixel) -> PROCESS_LINE/PROCESS_POINT (endpoint-pixel
//   deduplication via pixelInfo) -> DrawLine.c's Bresenham.
//   In DRAW mode there is no FillPolygon (stubEndSubPath) and open
//   subpaths are NOT closed.
// - CLIP (complex setClip(Shape), the DriverShadowedG2d
//   drawOnlyLineShadowSpecial case): setClip -> validateCompClip ->
//   native ShapeSpanIterator (a rasterizer DISTINCT from ProcessPath:
//   curves flattened by recursive subdivision flatness^2 = 1.0, crossings
//   at horizontal centers y+0.5 via fixed 16.16 DDA, half-open spans per
//   scanline, evenodd/nonzero winding rule) -> Region. Subpaths are ALWAYS
//   closed (HANDLECLOSE in moveto and pathdone).
// The C's Edge.p field is never read back after insertion: omitted.
// fill(Rectangle2D) and draw(Rectangle2D) do NOT go through these paths on
// the JVM side (parallelogram rules of the PixelToParallelogramConverter,
// applied by the caller RasterGraphics2D). draw(Line2D) is routed INSIDE
// drawThin as the converter does (floor + DrawLine.c's Bresenham).
/*
 * Copyright (c) 1996, 2025, Oracle and/or its affiliates. All rights reserved.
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

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.util.Arrays;

public final class NoAAFill {

    private NoAAFill() {}

    /** drawScanline of FillPath.c: INCLUSIVE span [x0, x1] on row y. */
    public interface ScanlineConsumer {
        void scanline(int x0, int x1, int y);
    }

    /** Sets one pixel of the DRAW path (SetPixel of DEFINE_SOLID_DRAWLINE).
     *  Duplicates from the JDK's pixelInfo mechanism are passed through as-is. */
    public interface PixelConsumer {
        void pixel(int x, int y);
    }

    /* ProcessPath.h */
    private static final int FWD_PREC = 7;
    private static final int MDP_PREC = 10;
    private static final int MDP_MULT = 1 << MDP_PREC;
    private static final int MDP_HALF_MULT = MDP_MULT >> 1;
    private static final int MDP_W_MASK = -MDP_MULT;
    private static final float UPPER_BND = Float.MAX_VALUE / 4.0f;
    private static final float LOWER_BND = -UPPER_BND;

    /* ProcessPath.c */
    private static final int MAX_CUB_SIZE = 256;
    private static final int MAX_QUAD_SIZE = 1024;
    private static final int DF_CUB_STEPS = 3;
    private static final int DF_QUAD_STEPS = 2;
    private static final int DF_CUB_SHIFT = FWD_PREC + DF_CUB_STEPS * 3 - MDP_PREC;
    private static final int DF_QUAD_SHIFT = FWD_PREC + DF_QUAD_STEPS * 2 - MDP_PREC;
    private static final int DF_CUB_COUNT = 1 << DF_CUB_STEPS;
    private static final int DF_QUAD_COUNT = 1 << DF_QUAD_STEPS;
    private static final int DF_CUB_DEC_BND = 1 << (DF_CUB_STEPS * 3 + FWD_PREC + 2);
    private static final int DF_CUB_INC_BND = 1 << (DF_CUB_STEPS * 3 + FWD_PREC - 1);
    private static final int DF_QUAD_DEC_BND = 1 << (DF_QUAD_STEPS * 2 + FWD_PREC + 2);
    private static final int CUB_A_MDP_MULT = 1 << FWD_PREC;
    private static final int CUB_B_MDP_MULT = 1 << (DF_CUB_STEPS + FWD_PREC + 1);
    private static final int CUB_C_MDP_MULT = 1 << (DF_CUB_STEPS * 2 + FWD_PREC);
    private static final int QUAD_A_MDP_MULT = 1 << FWD_PREC;
    private static final int QUAD_B_MDP_MULT = 1 << (DF_QUAD_STEPS + FWD_PREC);
    private static final int UPPER_OUT_BND = 1 << (30 - MDP_PREC);
    private static final int LOWER_OUT_BND = -UPPER_OUT_BND;
    private static final int EPSFX = 1;
    private static final float EPSF = ((float) EPSFX) / MDP_MULT;
    private static final int CALC_BND = 1 << (30 - MDP_PREC);
    private static final int DF_MAX_POINT = 256;

    private static final int CRES_MIN_CLIPPED = 0;
    private static final int CRES_MAX_CLIPPED = 1;
    private static final int CRES_NOT_CLIPPED = 2;
    private static final int CRES_INVISIBLE = 3;

    /* LineUtils.h */
    private static final int BUMP_NOOP = 0x0;
    private static final int BUMP_POS_PIXEL = 0x1;
    private static final int BUMP_NEG_PIXEL = 0x2;
    private static final int BUMP_POS_SCAN = 0x4;
    private static final int BUMP_NEG_SCAN = 0x8;

    /* DrawLine.c */
    private static final int OUTCODE_TOP = 1;
    private static final int OUTCODE_BOTTOM = 2;
    private static final int OUTCODE_LEFT = 4;
    private static final int OUTCODE_RIGHT = 8;
    private static final int BIG_MAX = (1 << 29) - 1;
    private static final int BIG_MIN = -(1 << 29);

    private static int abs32(int x) {
        return (x ^ (x >> 31)) - (x >> 31);
    }

    private static boolean isClipped(int res) {
        return res == CRES_MIN_CLIPPED || res == CRES_MAX_CLIPPED;
    }

    /** Flat path of LoopPipe.fill/draw: float coordinates + separate
     *  integer translation. */
    private static final class FlatPath {
        int transX;
        int transY;
        float[] coords = new float[24];
        byte[] types = new byte[8];
        int nc;
        int nt;
        int rule;
    }

    /** Construction shared by LoopPipe.fill and LoopPipe.draw (STROKE_THIN):
     *  coordinates are cast to float exactly as Path2D.Float does
     *  (currentSegment(float[]) = exactly the constructor's append), the
     *  INTEGER translation stays separate (transX/transY, added in float by
     *  ProcessPath), any other transform is applied in double by the
     *  PathIterator then cast to float. */
    private static FlatPath flatten(Shape s, AffineTransform tx) {
        FlatPath fp = new FlatPath();
        PathIterator pi;
        if (tx == null || tx.isIdentity()) {
            pi = s.getPathIterator(null);
        } else {
            double dx = tx.getTranslateX();
            double dy = tx.getTranslateY();
            if ((tx.getType() & ~AffineTransform.TYPE_TRANSLATION) == 0
                    && dx == (double) (int) dx && dy == (double) (int) dy) {
                /* SunGraphics2D.TRANSFORM_INT_TRANSLATE */
                fp.transX = (int) dx;
                fp.transY = (int) dy;
                pi = s.getPathIterator(null);
            } else {
                pi = s.getPathIterator(tx);
            }
        }
        fp.rule = pi.getWindingRule();
        float[] seg = new float[6];
        for (; !pi.isDone(); pi.next()) {
            int t = pi.currentSegment(seg);
            int need;
            switch (t) {
                case PathIterator.SEG_MOVETO:
                case PathIterator.SEG_LINETO: need = 2; break;
                case PathIterator.SEG_QUADTO: need = 4; break;
                case PathIterator.SEG_CUBICTO: need = 6; break;
                default: need = 0; break;
            }
            if (fp.nt == fp.types.length) {
                fp.types = Arrays.copyOf(fp.types, fp.nt * 2);
            }
            if (fp.nc + need > fp.coords.length) {
                fp.coords = Arrays.copyOf(fp.coords,
                        Math.max(fp.coords.length * 2, fp.nc + need));
            }
            fp.types[fp.nt++] = (byte) t;
            for (int j = 0; j < need; j++) {
                fp.coords[fp.nc++] = seg[j];
            }
        }
        return fp;
    }

    /** Reproduction of LoopPipe.fill: non-Rectangle2D shape, non-AA g2d,
     *  thin stroke, STROKE_DEFAULT hint. The clip = [0,w) x [0,h). */
    public static void fill(Shape s, AffineTransform tx, int w, int h, ScanlineConsumer out) {
        FlatPath fp = flatten(s, tx);
        doFillPath(0, 0, w, h, fp.transX, fp.transY,
                fp.coords, fp.nc, fp.types, fp.nt, false, fp.rule, out);
    }

    /** Reproduction of non-AA g2d.draw(Shape) with strokeState = STROKE_THIN
     *  (a fresh g2d's default stroke) and STROKE_DEFAULT hint: the shapepipe
     *  is the PixelToParallelogramConverter, which routes Line2D to
     *  drawGeneralLine (floor then DrawLine.c's Bresenham) and any other
     *  Shape to LoopPipe.draw -> doDrawPath. Rectangle2D is EXCLUDED
     *  (parallelogram path, the caller's rule as for fill).
     *  The clip = [0,w) x [0,h). */
    public static void drawThin(Shape s, AffineTransform tx, int w, int h, PixelConsumer out) {
        if (s instanceof java.awt.geom.Line2D) {
            java.awt.geom.Line2D l = (java.awt.geom.Line2D) s;
            drawGeneralLineThin(l.getX1(), l.getY1(), l.getX2(), l.getY2(), tx, w, h, out);
            return;
        }
        FlatPath fp = flatten(s, tx);
        doDrawPath(0, 0, w, h, fp.transX, fp.transY,
                fp.coords, fp.nc, fp.types, fp.nt, false, out);
    }

    /** drawGeneralLine of the PixelToParallelogramConverter, STROKE_THIN +
     *  non-PURE hint + LoopPipe outrenderer case: transformation in DOUBLE,
     *  floor() to integers (transX subtracted then re-added by
     *  LoopPipe.drawLine), then native DrawLine (LineUtils_ProcessLine).
     *  DrawLine.c's RefineBounds omitted: intersecting the clip with the
     *  line's bounding box changes no pixel of the line. */
    private static void drawGeneralLineThin(double ux1, double uy1, double ux2, double uy2,
                                            AffineTransform tx, int w, int h,
                                            PixelConsumer out) {
        double x1, y1, x2, y2;
        int transX = 0, transY = 0;
        if (tx == null || tx.isIdentity()) {
            /* SunGraphics2D.TRANSFORM_ISIDENT */
            x1 = ux1;
            y1 = uy1;
            x2 = ux2;
            y2 = uy2;
        } else if ((tx.getType() & ~AffineTransform.TYPE_TRANSLATION) == 0) {
            /* TRANSFORM_ANY_TRANSLATE / TRANSFORM_INT_TRANSLATE */
            double dx = tx.getTranslateX();
            double dy = tx.getTranslateY();
            if (dx == (double) (int) dx && dy == (double) (int) dy) {
                transX = (int) dx;
                transY = (int) dy;
            }
            x1 = ux1 + dx;
            y1 = uy1 + dy;
            x2 = ux2 + dx;
            y2 = uy2 + dy;
        } else {
            /* TRANSFORM_TRANSLATESCALE / TRANSFORM_GENERIC */
            double[] coords = {ux1, uy1, ux2, uy2};
            tx.transform(coords, 0, coords, 0, 2);
            x1 = coords[0];
            y1 = coords[1];
            x2 = coords[2];
            y2 = coords[3];
        }
        int ix1 = (int) Math.floor(x1 - transX);
        int iy1 = (int) Math.floor(y1 - transY);
        int ix2 = (int) Math.floor(x2 - transX);
        int iy2 = (int) Math.floor(y2 - transY);
        Drawer hnd = new Drawer(0, 0, w, h, false, out);
        hnd.drawLine(ix1 + transX, iy1 + transY, ix2 + transX, iy2 + transY);
    }

    /** w*h coverage mask (0 or 255) for the harness and the caller. */
    public static byte[] coveredMask(Shape s, AffineTransform tx, int w, int h) {
        final byte[] mask = new byte[w * h];
        final int mw = w;
        fill(s, tx, w, h, (x0, x1, y) -> {
            int base = y * mw;
            for (int x = x0; x <= x1; x++) {
                mask[base + x] = (byte) 0xFF;
            }
        });
        return mask;
    }

    /** doFillPath of ProcessPath.c. The clip [xMin,yMin,xMax,yMax) comes
     *  from FillPath.c's DrawHandler (rasInfo.bounds). fillRule =
     *  PathIterator.WIND_EVEN_ODD/WIND_NON_ZERO. strokePure = the
     *  VALUE_STROKE_PURE hint (false for the default hint). */
    public static boolean doFillPath(int clipXMin, int clipYMin, int clipXMax, int clipYMax,
                                     int transX, int transY,
                                     float[] coords, int maxCoords, byte[] types, int numTypes,
                                     boolean strokePure, int fillRule, ScanlineConsumer out) {
        Filler hnd = new Filler(clipXMin, clipYMin, clipXMax, clipYMax, strokePure, out);
        if (!hnd.processPath((float) transX, (float) transY, coords, maxCoords, types, numTypes)) {
            return false;
        }
        hnd.fillPolygon(fillRule);
        return true;
    }

    /** doDrawPath of ProcessPath.c. The clip comes from DrawPath.c's
     *  DrawHandler (rasInfo.bounds), which also bounds the Bresenham. */
    public static boolean doDrawPath(int clipXMin, int clipYMin, int clipXMax, int clipYMax,
                                     int transX, int transY,
                                     float[] coords, int maxCoords, byte[] types, int numTypes,
                                     boolean strokePure, PixelConsumer out) {
        Drawer hnd = new Drawer(clipXMin, clipYMin, clipXMax, clipYMax, strokePure, out);
        return hnd.processPath((float) transX, (float) transY, coords, maxCoords, types, numTypes);
    }

    /** ProcessHandler + DrawHandler of ProcessPath.c: the part shared by
     *  both modes (the C routes through pProcessFixedLine/pProcessEndSubPath
     *  and branches on clipMode; here the Filler and Drawer subclasses). */
    private abstract static class PathHandler {

        /* DrawHandler */
        int xMin, yMin, xMax, yMax;
        float xMinf, yMinf, xMaxf, yMaxf;
        final boolean strokePure;

        /* pixelInfo of ProcessPath (ignored in FILL mode) */
        final int[] pixelInfo = new int[5];

        /* Scratch of the TESTANDCLIP/CLIPCLAMP macros: [a1,b1,a2,b2,a3,b3] */
        final float[] fc = new float[6];
        final int[] ic = new int[6];

        PathHandler(int xMin, int yMin, int xMax, int yMax, boolean strokePure) {
            this.xMin = xMin;
            this.yMin = yMin;
            this.xMax = xMax;
            this.yMax = yMax;
            this.strokePure = strokePure;
        }

        /* clipMode == PH_MODE_DRAW_CLIP */
        abstract boolean drawClip();

        /* hnd->pProcessFixedLine (StoreFixedLine or ProcessFixedLine) */
        abstract void processFixedLine(int x1, int y1, int x2, int y2,
                                       boolean checkBounds, boolean endSubPath);

        /* hnd->pProcessEndSubPath (endSubPath or stubEndSubPath) */
        abstract void processEndSubPath();

        /* ===================== clipping macros ======================== */

        static int testAndClipF(float lineMin, float lineMax, float[] c, float a2, float b2) {
            float a1 = c[0];
            if (a1 < lineMin || a1 > lineMax) {
                double t;
                int res;
                if (a1 < lineMin) {
                    if (a2 < lineMin) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MIN_CLIPPED;
                    t = lineMin;
                } else {
                    if (a2 > lineMax) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MAX_CLIPPED;
                    t = lineMax;
                }
                c[1] = (float) (c[1] + ((t - a1) * (b2 - c[1])) / (a2 - a1));
                c[0] = (float) t;
                return res;
            }
            return CRES_NOT_CLIPPED;
        }

        static int testAndClipI(int lineMin, int lineMax, int[] c, int a2, int b2) {
            int a1 = c[0];
            if (a1 < lineMin || a1 > lineMax) {
                double t;
                int res;
                if (a1 < lineMin) {
                    if (a2 < lineMin) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MIN_CLIPPED;
                    t = lineMin;
                } else {
                    if (a2 > lineMax) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MAX_CLIPPED;
                    t = lineMax;
                }
                c[1] = (int) (c[1] + ((t - a1) * (b2 - c[1])) / (a2 - a1));
                c[0] = (int) t;
                return res;
            }
            return CRES_NOT_CLIPPED;
        }

        /* TESTANDCLIP instantiated with jint coordinates against jfloat
         * bounds (PROCESS_LINE): comparisons in float, interpolation in
         * double, back to int by truncation. */
        static int testAndClipIF(float lineMin, float lineMax, int[] c, int a2, int b2) {
            int a1 = c[0];
            if (a1 < lineMin || a1 > lineMax) {
                double t;
                int res;
                if (a1 < lineMin) {
                    if (a2 < lineMin) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MIN_CLIPPED;
                    t = lineMin;
                } else {
                    if (a2 > lineMax) {
                        return CRES_INVISIBLE;
                    }
                    res = CRES_MAX_CLIPPED;
                    t = lineMax;
                }
                c[1] = (int) (c[1] + ((t - a1) * (b2 - c[1])) / (a2 - a1));
                c[0] = (int) t;
                return res;
            }
            return CRES_NOT_CLIPPED;
        }

        /* CLIPCLAMP: a3/b3 = clamp point on the boundary (b3 = ORIGINAL
         * b1, a3 = clipped a1); the invisible-on-the-left case brings a1
         * and a2 back to LINE_MIN. */
        static int clipClampF(float lineMin, float lineMax, float[] c) {
            c[4] = c[0];
            c[5] = c[1];
            int res = testAndClipF(lineMin, lineMax, c, c[2], c[3]);
            if (res == CRES_MIN_CLIPPED || res == CRES_MAX_CLIPPED) {
                c[4] = c[0];
            } else if (res == CRES_INVISIBLE) {
                if (c[0] > lineMax) {
                    res = CRES_INVISIBLE;
                } else {
                    c[0] = lineMin;
                    c[2] = lineMin;
                    res = CRES_NOT_CLIPPED;
                }
            }
            return res;
        }

        static int clipClampI(int lineMin, int lineMax, int[] c) {
            c[4] = c[0];
            c[5] = c[1];
            int res = testAndClipI(lineMin, lineMax, c, c[2], c[3]);
            if (res == CRES_MIN_CLIPPED || res == CRES_MAX_CLIPPED) {
                c[4] = c[0];
            } else if (res == CRES_INVISIBLE) {
                if (c[0] > lineMax) {
                    res = CRES_INVISIBLE;
                } else {
                    c[0] = lineMin;
                    c[2] = lineMin;
                    res = CRES_NOT_CLIPPED;
                }
            }
            return res;
        }

        /* ========================= ProcessPath ========================= */

        boolean processPath(float transXf, float transYf,
                            float[] coords, int maxCoords, byte[] types, int numTypes) {
            float[] tCoords = new float[8];
            float[] closeCoord = new float[2];
            boolean skip = false;
            boolean subpathStarted = false;
            float lastX, lastY;
            int index = 0;

            pixelInfo[0] = 0;

            if (strokePure) {
                closeCoord[0] = -0.5f;
                closeCoord[1] = -0.5f;
                transXf -= 0.5f;
                transYf -= 0.5f;
            }

            /* ADJUST to the capabilities of the ProcessPath code */
            if (xMin < LOWER_OUT_BND) xMin = LOWER_OUT_BND; else if (xMin > UPPER_OUT_BND) xMin = UPPER_OUT_BND;
            if (yMin < LOWER_OUT_BND) yMin = LOWER_OUT_BND; else if (yMin > UPPER_OUT_BND) yMin = UPPER_OUT_BND;
            if (xMax < LOWER_OUT_BND) xMax = LOWER_OUT_BND; else if (xMax > UPPER_OUT_BND) xMax = UPPER_OUT_BND;
            if (yMax < LOWER_OUT_BND) yMax = LOWER_OUT_BND; else if (yMax > UPPER_OUT_BND) yMax = UPPER_OUT_BND;

            xMinf = xMin - 0.5f;
            yMinf = yMin - 0.5f;
            xMaxf = xMax - 0.5f - EPSF;
            yMaxf = yMax - 0.5f - EPSF;

            for (int i = 0; i < numTypes; i++) {
                switch (types[i]) {
                    case PathIterator.SEG_MOVETO:
                        if (index + 2 <= maxCoords) {
                            if (subpathStarted && !skip) {
                                if (!drawClip()) {
                                    if (tCoords[0] != closeCoord[0] || tCoords[1] != closeCoord[1]) {
                                        processLine(tCoords[0], tCoords[1], closeCoord[0], closeCoord[1]);
                                    }
                                }
                                processEndSubPath();
                            }
                            tCoords[0] = coords[index++] + transXf;
                            tCoords[1] = coords[index++] + transYf;
                            if (tCoords[0] < UPPER_BND && tCoords[0] > LOWER_BND
                                    && tCoords[1] < UPPER_BND && tCoords[1] > LOWER_BND) {
                                subpathStarted = true;
                                skip = false;
                                closeCoord[0] = tCoords[0];
                                closeCoord[1] = tCoords[1];
                            } else {
                                skip = true;
                            }
                        } else {
                            return false;
                        }
                        break;
                    case PathIterator.SEG_LINETO:
                        if (index + 2 <= maxCoords) {
                            lastX = tCoords[2] = coords[index++] + transXf;
                            lastY = tCoords[3] = coords[index++] + transYf;
                            if (lastX < UPPER_BND && lastX > LOWER_BND
                                    && lastY < UPPER_BND && lastY > LOWER_BND) {
                                if (skip) {
                                    tCoords[0] = closeCoord[0] = lastX;
                                    tCoords[1] = closeCoord[1] = lastY;
                                    subpathStarted = true;
                                    skip = false;
                                } else {
                                    processLine(tCoords[0], tCoords[1], tCoords[2], tCoords[3]);
                                    tCoords[0] = lastX;
                                    tCoords[1] = lastY;
                                }
                            }
                        } else {
                            return false;
                        }
                        break;
                    case PathIterator.SEG_QUADTO:
                        if (index + 4 <= maxCoords) {
                            tCoords[2] = coords[index++] + transXf;
                            tCoords[3] = coords[index++] + transYf;
                            lastX = tCoords[4] = coords[index++] + transXf;
                            lastY = tCoords[5] = coords[index++] + transYf;
                            if (lastX < UPPER_BND && lastX > LOWER_BND
                                    && lastY < UPPER_BND && lastY > LOWER_BND) {
                                if (skip) {
                                    tCoords[0] = closeCoord[0] = lastX;
                                    tCoords[1] = closeCoord[1] = lastY;
                                    subpathStarted = true;
                                    skip = false;
                                } else {
                                    if (tCoords[2] < UPPER_BND && tCoords[2] > LOWER_BND
                                            && tCoords[3] < UPPER_BND && tCoords[3] > LOWER_BND) {
                                        processQuad(tCoords);
                                    } else {
                                        processLine(tCoords[0], tCoords[1], tCoords[4], tCoords[5]);
                                    }
                                    tCoords[0] = lastX;
                                    tCoords[1] = lastY;
                                }
                            }
                        } else {
                            return false;
                        }
                        break;
                    case PathIterator.SEG_CUBICTO:
                        if (index + 6 <= maxCoords) {
                            tCoords[2] = coords[index++] + transXf;
                            tCoords[3] = coords[index++] + transYf;
                            tCoords[4] = coords[index++] + transXf;
                            tCoords[5] = coords[index++] + transYf;
                            lastX = tCoords[6] = coords[index++] + transXf;
                            lastY = tCoords[7] = coords[index++] + transYf;
                            if (lastX < UPPER_BND && lastX > LOWER_BND
                                    && lastY < UPPER_BND && lastY > LOWER_BND) {
                                if (skip) {
                                    tCoords[0] = closeCoord[0] = tCoords[6];
                                    tCoords[1] = closeCoord[1] = tCoords[7];
                                    subpathStarted = true;
                                    skip = false;
                                } else {
                                    if (tCoords[2] < UPPER_BND && tCoords[2] > LOWER_BND
                                            && tCoords[3] < UPPER_BND && tCoords[3] > LOWER_BND
                                            && tCoords[4] < UPPER_BND && tCoords[4] > LOWER_BND
                                            && tCoords[5] < UPPER_BND && tCoords[5] > LOWER_BND) {
                                        processCubic(tCoords);
                                    } else {
                                        processLine(tCoords[0], tCoords[1], tCoords[6], tCoords[7]);
                                    }
                                    tCoords[0] = lastX;
                                    tCoords[1] = lastY;
                                }
                            }
                        } else {
                            return false;
                        }
                        break;
                    case PathIterator.SEG_CLOSE:
                        if (subpathStarted && !skip) {
                            skip = false;
                            if (tCoords[0] != closeCoord[0] || tCoords[1] != closeCoord[1]) {
                                processLine(tCoords[0], tCoords[1], closeCoord[0], closeCoord[1]);
                                tCoords[0] = closeCoord[0];
                                tCoords[1] = closeCoord[1];
                            }
                            processEndSubPath();
                        }
                        break;
                }
            }

            /* Closing of unclosed subpaths (FILL mode only; DRAW mode
             * does not draw the implicit closing line) */
            if (subpathStarted && !skip) {
                if (!drawClip()) {
                    if (tCoords[0] != closeCoord[0] || tCoords[1] != closeCoord[1]) {
                        processLine(tCoords[0], tCoords[1], closeCoord[0], closeCoord[1]);
                    }
                }
                processEndSubPath();
            }
            return true;
        }

        /* ProcessLine, PH_MODE_DRAW_CLIP and PH_MODE_FILL_CLIP branches */
        private void processLine(float px1, float py1, float px2, float py2) {
            float x1 = px1, y1 = py1, x2 = px2, y2 = py2;
            float x3, y3;
            int res;
            boolean clipped;
            boolean lastClipped;
            float lxMin = xMinf, lyMin = yMinf, lxMax = xMaxf, lyMax = yMaxf;
            float[] c = fc;

            c[0] = y1; c[1] = x1;
            res = testAndClipF(lyMin, lyMax, c, y2, x2);
            if (res == CRES_INVISIBLE) return;
            clipped = isClipped(res);
            y1 = c[0]; x1 = c[1];

            c[0] = y2; c[1] = x2;
            res = testAndClipF(lyMin, lyMax, c, y1, x1);
            if (res == CRES_INVISIBLE) return;
            lastClipped = isClipped(res);
            clipped = clipped || lastClipped;
            y2 = c[0]; x2 = c[1];

            if (drawClip()) {
                c[0] = x1; c[1] = y1;
                res = testAndClipF(lxMin, lxMax, c, x2, y2);
                if (res == CRES_INVISIBLE) return;
                clipped = clipped || isClipped(res);
                x1 = c[0]; y1 = c[1];

                c[0] = x2; c[1] = y2;
                res = testAndClipF(lxMin, lxMax, c, x1, y1);
                if (res == CRES_INVISIBLE) return;
                lastClipped = lastClipped || isClipped(res);
                clipped = clipped || lastClipped;
                x2 = c[0]; y2 = c[1];

                int fX1 = (int) (x1 * MDP_MULT);
                int fY1 = (int) (y1 * MDP_MULT);
                int fX2 = (int) (x2 * MDP_MULT);
                int fY2 = (int) (y2 * MDP_MULT);

                /* checkBounds enabled when clipped, to avoid out-of-bounds
                 * caused by rounding; lastClipped signals the end of the
                 * subpath (bounds exit) */
                processFixedLine(fX1, fY1, fX2, fY2, clipped, lastClipped);
            } else {
                /* Clamp starting from the segment's first vertex */
                c[0] = x1; c[1] = y1; c[2] = x2; c[3] = y2;
                res = clipClampF(lxMin, lxMax, c);
                x1 = c[0]; y1 = c[1]; x2 = c[2]; y2 = c[3]; x3 = c[4]; y3 = c[5];
                int fX1 = (int) (x1 * MDP_MULT);
                int fY1 = (int) (y1 * MDP_MULT);

                if (res == CRES_MIN_CLIPPED) {
                    int fX3 = (int) (x3 * MDP_MULT);
                    int fY3 = (int) (y3 * MDP_MULT);
                    processFixedLine(fX3, fY3, fX1, fY1, false, lastClipped);
                } else if (res == CRES_INVISIBLE) {
                    return;
                }

                /* Clamp starting from the segment's last vertex */
                c[0] = x2; c[1] = y2; c[2] = x1; c[3] = y1;
                res = clipClampF(lxMin, lxMax, c);
                x2 = c[0]; y2 = c[1]; x3 = c[4]; y3 = c[5];
                lastClipped = lastClipped || (res == CRES_MAX_CLIPPED);

                int fX2 = (int) (x2 * MDP_MULT);
                int fY2 = (int) (y2 * MDP_MULT);
                processFixedLine(fX1, fY1, fX2, fY2, false, lastClipped);

                if (res == CRES_MIN_CLIPPED) {
                    int fX3 = (int) (x3 * MDP_MULT);
                    int fY3 = (int) (y3 * MDP_MULT);
                    processFixedLine(fX2, fY2, fX3, fY3, false, lastClipped);
                }
            }
        }

        /* ====================== quads and cubics ======================= */

        private void processQuad(float[] coords) {
            double[] params = new double[2];
            int cnt = 0;
            double param;

            if ((coords[0] > coords[2] || coords[2] > coords[4])
                    && (coords[0] < coords[2] || coords[2] < coords[4])) {
                double ax = coords[0] - 2 * coords[2] + coords[4];
                if (ax != 0) {
                    double bx = coords[0] - coords[2];
                    param = bx / ax;
                    if (param < 1.0 && param > 0.0) {
                        params[cnt++] = param;
                    }
                }
            }

            if ((coords[1] > coords[3] || coords[3] > coords[5])
                    && (coords[1] < coords[3] || coords[3] < coords[5])) {
                double ay = coords[1] - 2 * coords[3] + coords[5];
                if (ay != 0) {
                    double by = coords[1] - coords[3];
                    param = by / ay;
                    if (param < 1.0 && param > 0.0) {
                        if (cnt > 0) {
                            if (params[0] > param) {
                                params[cnt++] = params[0];
                                params[0] = param;
                            } else if (params[0] < param) {
                                params[cnt++] = param;
                            }
                        } else {
                            params[cnt++] = param;
                        }
                    }
                }
            }

            switch (cnt) {
                case 0:
                    break;
                case 1:
                    processFirstMonotonicPartOfQuad(coords, (float) params[0]);
                    break;
                case 2:
                    processFirstMonotonicPartOfQuad(coords, (float) params[0]);
                    param = params[1] - params[0];
                    if (param > 0) {
                        processFirstMonotonicPartOfQuad(coords,
                                (float) (param / (1.0 - params[0])));
                    }
                    break;
            }

            processMonotonicQuad(coords);
        }

        private void processFirstMonotonicPartOfQuad(float[] coords, float t) {
            float[] coords1 = new float[6];

            coords1[0] = coords[0];
            coords1[1] = coords[1];
            coords1[2] = coords[0] + t * (coords[2] - coords[0]);
            coords1[3] = coords[1] + t * (coords[3] - coords[1]);
            coords[2] = coords[2] + t * (coords[4] - coords[2]);
            coords[3] = coords[3] + t * (coords[5] - coords[3]);
            coords[0] = coords1[4] = coords1[2] + t * (coords[2] - coords1[2]);
            coords[1] = coords1[5] = coords1[3] + t * (coords[3] - coords1[3]);

            processMonotonicQuad(coords1);
        }

        private void processMonotonicQuad(float[] coords) {
            float cxMin, cxMax, cyMin, cyMax;

            cxMin = cxMax = coords[0];
            cyMin = cyMax = coords[1];
            if (coords[2] < cxMin) cxMin = coords[2];
            if (coords[2] > cxMax) cxMax = coords[2];
            if (coords[3] < cyMin) cyMin = coords[3];
            if (coords[3] > cyMax) cyMax = coords[3];
            if (coords[4] < cxMin) cxMin = coords[4];
            if (coords[4] > cxMax) cxMax = coords[4];
            if (coords[5] < cyMin) cyMin = coords[5];
            if (coords[5] > cyMax) cyMax = coords[5];

            if (drawClip()) {
                /* DRAW mode: skip curves entirely out of bounds */
                if (xMaxf < cxMin || xMinf > cxMax
                        || yMaxf < cyMin || yMinf > cyMax) {
                    return;
                }
            } else {
                /* FILL mode: skip above/below/behind the right boundary,
                 * clamp on the left boundary */
                if (yMaxf < cyMin || yMinf > cyMax || xMaxf < cxMin) {
                    return;
                }
                if (xMinf > cxMax) {
                    coords[0] = coords[2] = coords[4] = xMinf;
                }
            }

            if (cxMax - cxMin > MAX_QUAD_SIZE || cyMax - cyMin > MAX_QUAD_SIZE) {
                float[] coords1 = new float[6];
                coords1[4] = coords[4];
                coords1[5] = coords[5];
                coords1[2] = (coords[2] + coords[4]) / 2.0f;
                coords1[3] = (coords[3] + coords[5]) / 2.0f;
                coords[2] = (coords[0] + coords[2]) / 2.0f;
                coords[3] = (coords[1] + coords[3]) / 2.0f;
                coords[4] = coords1[0] = (coords[2] + coords1[2]) / 2.0f;
                coords[5] = coords1[1] = (coords[3] + coords1[3]) / 2.0f;

                processMonotonicQuad(coords);
                processMonotonicQuad(coords1);
            } else {
                drawMonotonicQuad(coords,
                        xMinf >= cxMin || xMaxf <= cxMax
                                || yMinf >= cyMin || yMaxf <= cyMax);
            }
        }

        private void drawMonotonicQuad(float[] coords, boolean checkBounds) {
            int x0 = (int) (coords[0] * MDP_MULT);
            int y0 = (int) (coords[1] * MDP_MULT);

            int xe = (int) (coords[4] * MDP_MULT);
            int ye = (int) (coords[5] * MDP_MULT);

            int px = (x0 & (~MDP_W_MASK)) << DF_QUAD_SHIFT;
            int py = (y0 & (~MDP_W_MASK)) << DF_QUAD_SHIFT;

            int count = DF_QUAD_COUNT;
            int shift = DF_QUAD_SHIFT;

            int ax = (int) ((coords[0] - 2 * coords[2] + coords[4]) * QUAD_A_MDP_MULT);
            int ay = (int) ((coords[1] - 2 * coords[3] + coords[5]) * QUAD_A_MDP_MULT);

            int bx = (int) ((-2 * coords[0] + 2 * coords[2]) * QUAD_B_MDP_MULT);
            int by = (int) ((-2 * coords[1] + 2 * coords[3]) * QUAD_B_MDP_MULT);

            int ddpx = 2 * ax;
            int ddpy = 2 * ay;

            int dpx = ax + bx;
            int dpy = ay + by;

            int x1, y1;
            int x2 = x0;
            int y2 = y0;

            int maxDD = Math.max(abs32(ddpx), abs32(ddpy));
            int x0w = x0 & MDP_W_MASK;
            int y0w = y0 & MDP_W_MASK;

            int dx = xe - x0;
            int dy = ye - y0;

            while (maxDD > DF_QUAD_DEC_BND) {
                dpx = (dpx << 1) - ax;
                dpy = (dpy << 1) - ay;
                count <<= 1;
                maxDD >>= 2;
                px <<= 2;
                py <<= 2;
                shift += 2;
            }

            while (count-- > 1) {
                px += dpx;
                py += dpy;

                dpx += ddpx;
                dpy += ddpy;

                x1 = x2;
                y1 = y2;

                x2 = x0w + (px >> shift);
                y2 = y0w + (py >> shift);

                if (((xe - x2) ^ dx) < 0) {
                    x2 = xe;
                }
                if (((ye - y2) ^ dy) < 0) {
                    y2 = ye;
                }

                processFixedLine(x1, y1, x2, y2, checkBounds, false);
            }

            processFixedLine(x2, y2, xe, ye, checkBounds, false);
        }

        private static int solveQuadInRange(double a, double b, double c, double[] res, int rcnt) {
            double param;
            if (a != 0) {
                double d = b * b - 4 * a * c;
                double q;
                if (d < 0) {
                    return rcnt;
                }
                d = Math.sqrt(d);
                if (b < 0) {
                    d = -d;
                }
                q = (b + d) / -2.0;
                param = q / a;
                if (param < 1.0 && param > 0.0) {
                    res[rcnt++] = param;
                }
                if (d == 0 || q == 0) {
                    return rcnt;
                }
                param = c / q;
                if (param < 1.0 && param > 0.0) {
                    res[rcnt++] = param;
                }
            } else {
                if (b == 0) {
                    return rcnt;
                }
                param = -c / b;
                if (param < 1.0 && param > 0.0) {
                    res[rcnt++] = param;
                }
            }
            return rcnt;
        }

        private void processCubic(float[] coords) {
            double[] params = new double[4];
            int cnt = 0;

            if ((coords[0] > coords[2] || coords[2] > coords[4] || coords[4] > coords[6])
                    && (coords[0] < coords[2] || coords[2] < coords[4] || coords[4] < coords[6])) {
                double ax = -coords[0] + 3 * coords[2] - 3 * coords[4] + coords[6];
                double bx = 2 * (coords[0] - 2 * coords[2] + coords[4]);
                double cx = -coords[0] + coords[2];
                cnt = solveQuadInRange(ax, bx, cx, params, cnt);
            }

            if ((coords[1] > coords[3] || coords[3] > coords[5] || coords[5] > coords[7])
                    && (coords[1] < coords[3] || coords[3] < coords[5] || coords[5] < coords[7])) {
                double ay = -coords[1] + 3 * coords[3] - 3 * coords[5] + coords[7];
                double by = 2 * (coords[1] - 2 * coords[3] + coords[5]);
                double cy = -coords[1] + coords[3];
                cnt = solveQuadInRange(ay, by, cy, params, cnt);
            }

            if (cnt > 0) {
                /* Insertion sort, tiny size */
                for (int i = 1; i < cnt; i++) {
                    double value = params[i];
                    int j;
                    for (j = i - 1; j >= 0 && params[j] > value; j--) {
                        params[j + 1] = params[j];
                    }
                    params[j + 1] = value;
                }

                processFirstMonotonicPartOfCubic(coords, (float) params[0]);
                for (int i = 1; i < cnt; i++) {
                    double param = params[i] - params[i - 1];
                    if (param > 0) {
                        processFirstMonotonicPartOfCubic(coords,
                                (float) (param / (1.0 - params[i - 1])));
                    }
                }
            }

            processMonotonicCubic(coords);
        }

        private void processFirstMonotonicPartOfCubic(float[] coords, float t) {
            float[] coords1 = new float[8];
            float tx, ty;

            coords1[0] = coords[0];
            coords1[1] = coords[1];
            tx = coords[2] + t * (coords[4] - coords[2]);
            ty = coords[3] + t * (coords[5] - coords[3]);
            coords1[2] = coords[0] + t * (coords[2] - coords[0]);
            coords1[3] = coords[1] + t * (coords[3] - coords[1]);
            coords1[4] = coords1[2] + t * (tx - coords1[2]);
            coords1[5] = coords1[3] + t * (ty - coords1[3]);
            coords[4] = coords[4] + t * (coords[6] - coords[4]);
            coords[5] = coords[5] + t * (coords[7] - coords[5]);
            coords[2] = tx + t * (coords[4] - tx);
            coords[3] = ty + t * (coords[5] - ty);
            coords[0] = coords1[6] = coords1[4] + t * (coords[2] - coords1[4]);
            coords[1] = coords1[7] = coords1[5] + t * (coords[3] - coords1[5]);

            processMonotonicCubic(coords1);
        }

        private void processMonotonicCubic(float[] coords) {
            float tx, ty;
            float cxMin, cxMax, cyMin, cyMax;

            cxMin = cxMax = coords[0];
            cyMin = cyMax = coords[1];
            if (coords[2] < cxMin) cxMin = coords[2];
            if (coords[2] > cxMax) cxMax = coords[2];
            if (coords[3] < cyMin) cyMin = coords[3];
            if (coords[3] > cyMax) cyMax = coords[3];
            if (coords[4] < cxMin) cxMin = coords[4];
            if (coords[4] > cxMax) cxMax = coords[4];
            if (coords[5] < cyMin) cyMin = coords[5];
            if (coords[5] > cyMax) cyMax = coords[5];
            if (coords[6] < cxMin) cxMin = coords[6];
            if (coords[6] > cxMax) cxMax = coords[6];
            if (coords[7] < cyMin) cyMin = coords[7];
            if (coords[7] > cyMax) cyMax = coords[7];

            if (drawClip()) {
                /* DRAW mode: skip curves entirely out of bounds */
                if (xMaxf < cxMin || xMinf > cxMax
                        || yMaxf < cyMin || yMinf > cyMax) {
                    return;
                }
            } else {
                if (yMaxf < cyMin || yMinf > cyMax || xMaxf < cxMin) {
                    return;
                }
                if (xMinf > cxMax) {
                    coords[0] = coords[2] = coords[4] = coords[6] = xMinf;
                }
            }

            if (cxMax - cxMin > MAX_CUB_SIZE || cyMax - cyMin > MAX_CUB_SIZE) {
                float[] coords1 = new float[8];
                coords1[6] = coords[6];
                coords1[7] = coords[7];
                coords1[4] = (coords[4] + coords[6]) / 2.0f;
                coords1[5] = (coords[5] + coords[7]) / 2.0f;
                tx = (coords[2] + coords[4]) / 2.0f;
                ty = (coords[3] + coords[5]) / 2.0f;
                coords1[2] = (tx + coords1[4]) / 2.0f;
                coords1[3] = (ty + coords1[5]) / 2.0f;
                coords[2] = (coords[0] + coords[2]) / 2.0f;
                coords[3] = (coords[1] + coords[3]) / 2.0f;
                coords[4] = (coords[2] + tx) / 2.0f;
                coords[5] = (coords[3] + ty) / 2.0f;
                coords[6] = coords1[0] = (coords[4] + coords1[2]) / 2.0f;
                coords[7] = coords1[1] = (coords[5] + coords1[3]) / 2.0f;

                processMonotonicCubic(coords);
                processMonotonicCubic(coords1);
            } else {
                drawMonotonicCubic(coords,
                        xMinf > cxMin || xMaxf < cxMax
                                || yMinf > cyMin || yMaxf < cyMax);
            }
        }

        private void drawMonotonicCubic(float[] coords, boolean checkBounds) {
            int x0 = (int) (coords[0] * MDP_MULT);
            int y0 = (int) (coords[1] * MDP_MULT);

            int xe = (int) (coords[6] * MDP_MULT);
            int ye = (int) (coords[7] * MDP_MULT);

            int px = (x0 & (~MDP_W_MASK)) << DF_CUB_SHIFT;
            int py = (y0 & (~MDP_W_MASK)) << DF_CUB_SHIFT;

            int incStepBnd1 = DF_CUB_INC_BND;
            int incStepBnd2 = DF_CUB_INC_BND << 1;
            int decStepBnd1 = DF_CUB_DEC_BND;
            int decStepBnd2 = DF_CUB_DEC_BND << 1;

            int count = DF_CUB_COUNT;
            int shift = DF_CUB_SHIFT;

            int ax = (int) ((-coords[0] + 3 * coords[2] - 3 * coords[4] + coords[6]) * CUB_A_MDP_MULT);
            int ay = (int) ((-coords[1] + 3 * coords[3] - 3 * coords[5] + coords[7]) * CUB_A_MDP_MULT);

            int bx = (int) ((3 * coords[0] - 6 * coords[2] + 3 * coords[4]) * CUB_B_MDP_MULT);
            int by = (int) ((3 * coords[1] - 6 * coords[3] + 3 * coords[5]) * CUB_B_MDP_MULT);

            int cx = (int) ((-3 * coords[0] + 3 * coords[2]) * CUB_C_MDP_MULT);
            int cy = (int) ((-3 * coords[1] + 3 * coords[3]) * CUB_C_MDP_MULT);

            int dddpx = 6 * ax;
            int dddpy = 6 * ay;

            int ddpx = dddpx + bx;
            int ddpy = dddpy + by;

            int dpx = ax + (bx >> 1) + cx;
            int dpy = ay + (by >> 1) + cy;

            int x1, y1;
            int x2 = x0;
            int y2 = y0;

            int x0w = x0 & MDP_W_MASK;
            int y0w = y0 & MDP_W_MASK;

            int dx = xe - x0;
            int dy = ye - y0;

            while (count > 0) {
                /* abs(ddp[xy]) > decStepBnd1, unsigned form of the C */
                while (Integer.compareUnsigned(ddpx + decStepBnd1, decStepBnd2) > 0
                        || Integer.compareUnsigned(ddpy + decStepBnd1, decStepBnd2) > 0) {
                    ddpx = (ddpx << 1) - dddpx;
                    ddpy = (ddpy << 1) - dddpy;
                    dpx = (dpx << 2) - (ddpx >> 1);
                    dpy = (dpy << 2) - (ddpy >> 1);
                    count <<= 1;
                    decStepBnd1 <<= 3;
                    decStepBnd2 <<= 3;
                    incStepBnd1 <<= 3;
                    incStepBnd2 <<= 3;
                    px <<= 3;
                    py <<= 3;
                    shift += 3;
                }

                /* abs(dp[xy]) <= incStepBnd1, even steps only */
                while (((count & 1) ^ 1) != 0 && shift > DF_CUB_SHIFT
                        && Integer.compareUnsigned(dpx + incStepBnd1, incStepBnd2) <= 0
                        && Integer.compareUnsigned(dpy + incStepBnd1, incStepBnd2) <= 0) {
                    dpx = (dpx >> 2) + (ddpx >> 3);
                    dpy = (dpy >> 2) + (ddpy >> 3);
                    ddpx = (ddpx + dddpx) >> 1;
                    ddpy = (ddpy + dddpy) >> 1;
                    count >>= 1;
                    decStepBnd1 >>= 3;
                    decStepBnd2 >>= 3;
                    incStepBnd1 >>= 3;
                    incStepBnd2 >>= 3;
                    px >>= 3;
                    py >>= 3;
                    shift -= 3;
                }

                count--;

                if (count != 0) {
                    px += dpx;
                    py += dpy;

                    dpx += ddpx;
                    dpy += ddpy;
                    ddpx += dddpx;
                    ddpy += dddpy;

                    x1 = x2;
                    y1 = y2;

                    x2 = x0w + (px >> shift);
                    y2 = y0w + (py >> shift);

                    if (((xe - x2) ^ dx) < 0) {
                        x2 = xe;
                    }
                    if (((ye - y2) ^ dy) < 0) {
                        y2 = ye;
                    }

                    processFixedLine(x1, y1, x2, y2, checkBounds, false);
                } else {
                    processFixedLine(x2, y2, xe, ye, checkBounds, false);
                }
            }
        }
    }

    /** FILL mode: pProcessFixedLine = StoreFixedLine,
     *  pProcessEndSubPath = endSubPath, clipMode = PH_MODE_FILL_CLIP. */
    private static final class Filler extends PathHandler {

        final ScanlineConsumer out;

        /* FillData (flattened Point structs; implicit prev/next = i-1/i+1) */
        int[] plgX = new int[DF_MAX_POINT];
        int[] plgY = new int[DF_MAX_POINT];
        boolean[] plgLast = new boolean[DF_MAX_POINT];
        int plgSize;
        int plgYMin, plgYMax;

        /* FillPolygon edges (indices, -1 = NULL) */
        int[] edgeX, edgeDx, edgeDir, edgePrev, edgeNext;
        int nact;
        int activeList;

        Filler(int xMin, int yMin, int xMax, int yMax, boolean strokePure, ScanlineConsumer out) {
            super(xMin, yMin, xMax, yMax, strokePure);
            this.out = out;
        }

        @Override
        boolean drawClip() {
            return false;
        }

        @Override
        void processFixedLine(int x1, int y1, int x2, int y2,
                              boolean checkBounds, boolean endSubPath) {
            storeFixedLine(x1, y1, x2, y2, checkBounds, endSubPath);
        }

        @Override
        void processEndSubPath() {
            if (plgSize != 0) {
                plgLast[plgSize - 1] = true;
            }
        }

        /* ================== StoreFixedLine and FillData ================= */

        private void storeFixedLine(int x1, int y1, int x2, int y2,
                                    boolean checkBounds, boolean endSubPath) {
            if (checkBounds) {
                boolean lastClipped;

                int outXMin = (int) (xMinf * MDP_MULT);
                int outXMax = (int) (xMaxf * MDP_MULT);
                int outYMin = (int) (yMinf * MDP_MULT);
                int outYMax = (int) (yMaxf * MDP_MULT);

                int[] c = ic;
                c[0] = y1; c[1] = x1;
                int res = testAndClipI(outYMin, outYMax, c, y2, x2);
                if (res == CRES_INVISIBLE) return;
                y1 = c[0]; x1 = c[1];

                c[0] = y2; c[1] = x2;
                res = testAndClipI(outYMin, outYMax, c, y1, x1);
                if (res == CRES_INVISIBLE) return;
                y2 = c[0]; x2 = c[1];
                lastClipped = isClipped(res);

                /* Clamp starting from the segment's first vertex */
                c[0] = x1; c[1] = y1; c[2] = x2; c[3] = y2;
                res = clipClampI(outXMin, outXMax, c);
                x1 = c[0]; y1 = c[1]; x2 = c[2]; y2 = c[3];
                int x3 = c[4], y3 = c[5];

                if (res == CRES_MIN_CLIPPED) {
                    storeFixedLine(x3, y3, x1, y1, false, lastClipped);
                } else if (res == CRES_INVISIBLE) {
                    return;
                }

                /* Clamp starting from the segment's last vertex */
                c[0] = x2; c[1] = y2; c[2] = x1; c[3] = y1;
                res = clipClampI(outXMin, outXMax, c);
                x2 = c[0]; y2 = c[1]; x1 = c[2]; y1 = c[3];
                x3 = c[4]; y3 = c[5];
                lastClipped = lastClipped || (res == CRES_MAX_CLIPPED);

                storeFixedLine(x1, y1, x2, y2, false, lastClipped);

                if (res == CRES_MIN_CLIPPED) {
                    storeFixedLine(x2, y2, x3, y3, false, lastClipped);
                }
                return;
            }

            /* First point of the segment only if the path is empty or was
             * just terminated */
            if (plgSize == 0 || plgLast[plgSize - 1]) {
                fdAddPoint(x1, y1, false);
            }
            fdAddPoint(x2, y2, false);
            if (endSubPath) {
                plgLast[plgSize - 1] = true;
            }
        }

        private void fdAddPoint(int x, int y, boolean lastPt) {
            if (plgSize >= plgX.length) {
                int newMax = plgX.length * 2;
                plgX = Arrays.copyOf(plgX, newMax);
                plgY = Arrays.copyOf(plgY, newMax);
                plgLast = Arrays.copyOf(plgLast, newMax);
            }
            plgX[plgSize] = x;
            plgY[plgSize] = y;
            plgLast[plgSize] = lastPt;
            if (plgSize != 0) {
                if (plgYMin > y) plgYMin = y;
                if (plgYMax < y) plgYMax = y;
            } else {
                plgYMin = y;
                plgYMax = y;
            }
            plgSize++;
        }

        /* ========================= FillPolygon ========================= */

        void fillPolygon(int fillRule) {
            int rightBnd = xMax - 1;
            int plgYMinL = plgYMin;
            int plgYMaxL = plgYMax;
            int n = plgSize;

            int hashSize = ((plgYMaxL - plgYMinL) >> MDP_PREC) + 4;
            int hashOffset = (plgYMinL - 1) & MDP_W_MASK;

            int counterMask = (fillRule == PathIterator.WIND_NON_ZERO) ? -1 : 1;

            if (n <= 1) return;

            int[] yHash = new int[hashSize];
            Arrays.fill(yHash, -1);
            int[] nextByY = new int[n];
            int[] ptEdge = new int[n];
            Arrays.fill(ptEdge, -1);

            /* Points hashed by scanline interval (scanlines run through
             * pixel centers); LIFO chain like the C */
            for (int i = 0; i < n; i++) {
                int hb = (plgY[i] - hashOffset - 1) >> MDP_PREC;
                nextByY[i] = yHash[hb];
                yHash[hb] = i;
            }

            edgeX = new int[n];
            edgeDx = new int[n];
            edgeDir = new int[n];
            edgePrev = new int[n];
            edgeNext = new int[n];
            nact = 0;
            activeList = -1;

            for (int y = hashOffset + MDP_MULT, k = 0;
                 y <= plgYMaxL && k < hashSize; y += MDP_MULT, k++) {
                for (int pt = yHash[k]; pt != -1; pt = nextByY[pt]) {
                    int prevPt = pt - 1;
                    if (prevPt >= 0 && !plgLast[prevPt]) {
                        if (ptEdge[prevPt] != -1 && plgY[prevPt] <= y) {
                            deleteActive(ptEdge[prevPt]);
                            ptEdge[prevPt] = -1;
                        } else if (plgY[prevPt] > y) {
                            insertActive(prevPt, y, ptEdge);
                        }
                    }

                    int nextPt = (pt + 1 < n) ? pt + 1 : -1;
                    if (!plgLast[pt] && nextPt != -1) {
                        if (ptEdge[pt] != -1 && plgY[nextPt] <= y) {
                            deleteActive(ptEdge[pt]);
                            ptEdge[pt] = -1;
                        } else if (plgY[nextPt] > y) {
                            insertActive(pt, y, ptEdge);
                        }
                    }
                }

                if (activeList == -1) continue;

                lbubbleSortActive();

                /* Fix-up of the back links after the sort */
                int prevEdge = -1;
                for (int ce = activeList; ce != -1; ce = edgeNext[ce]) {
                    edgePrev[ce] = prevEdge;
                    prevEdge = ce;
                }

                int xl = xMin;
                int xr = xMin;
                int counter = 0;
                int drawing = 0;
                for (int ce = activeList; ce != -1; ce = edgeNext[ce]) {
                    counter += edgeDir[ce];
                    if ((counter & counterMask) != 0 && drawing == 0) {
                        xl = (edgeX[ce] + MDP_MULT - 1) >> MDP_PREC;
                        drawing = 1;
                    }

                    if ((counter & counterMask) == 0 && drawing != 0) {
                        xr = (edgeX[ce] - 1) >> MDP_PREC;
                        if (xl <= xr) {
                            out.scanline(xl, xr, y >> MDP_PREC);
                        }
                        drawing = 0;
                    }

                    edgeX[ce] += edgeDx[ce];
                }

                /* Draw up to the right boundary for shapes clipped on the
                 * right (half-open contours) */
                if (drawing != 0 && xl <= rightBnd) {
                    out.scanline(xl, rightBnd, y >> MDP_PREC);
                }
            }
        }

        private void insertActive(int pnt, int cy, int[] ptEdge) {
            int np = pnt + 1;
            if (plgY[pnt] == plgY[np]) {
                /* Horizontal segments ignored */
                return;
            }
            int ne = nact;
            int dX = plgX[np] - plgX[pnt];
            int dY = plgY[np] - plgY[pnt];
            int dy;
            if (plgY[pnt] < plgY[np]) {
                edgeDir[ne] = -1;
                edgeX[ne] = plgX[pnt];
                dy = cy - plgY[pnt];
            } else {
                edgeDir[ne] = 1;
                edgeX[ne] = plgX[np];
                dy = cy - plgY[np];
            }

            /* Only dX matters: dY is the denominator and abs(dy) < MDP_MULT */
            if (abs32(dX) > CALC_BND) {
                edgeDx[ne] = (int) ((((double) dX) * MDP_MULT) / dY);
                edgeX[ne] += (int) ((((double) dX) * dy) / dY);
            } else {
                edgeDx[ne] = (dX << MDP_PREC) / dY;
                edgeX[ne] += (dX * dy) / dY;
            }

            edgeNext[ne] = activeList;
            edgePrev[ne] = -1;
            if (activeList != -1) {
                edgePrev[activeList] = ne;
            }
            activeList = ne;
            ptEdge[pnt] = ne;
            nact++;
        }

        private void deleteActive(int e) {
            int prevp = edgePrev[e];
            int nextp = edgeNext[e];
            if (prevp != -1) {
                edgeNext[prevp] = nextp;
            } else {
                activeList = nextp;
            }
            if (nextp != -1) {
                edgePrev[nextp] = prevp;
            }
        }

        /* LBUBBLE_SORT: the C's bubble sort reproduced as-is, including the
         * swap of equals (>=), decisive for the order of same-x edges */
        private void lbubbleSortActive() {
            int s = -1;
            int wasSwap = 1;
            while (s != edgeNext[activeList] && wasSwap != 0) {
                int r = activeList;
                int p = activeList;
                int q = edgeNext[p];
                wasSwap = 0;
                while (p != s) {
                    if (edgeX[p] >= edgeX[q]) {
                        wasSwap = 1;
                        if (p == activeList) {
                            int temp = edgeNext[q];
                            edgeNext[q] = p;
                            edgeNext[p] = temp;
                            activeList = q;
                            r = q;
                        } else {
                            int temp = edgeNext[q];
                            edgeNext[q] = p;
                            edgeNext[p] = temp;
                            edgeNext[r] = q;
                            r = q;
                        }
                    } else {
                        r = p;
                        p = edgeNext[p];
                    }
                    q = edgeNext[p];
                    if (q == s) {
                        s = p;
                    }
                }
            }
        }
    }

    /** DRAW mode: pProcessFixedLine = ProcessFixedLine,
     *  pProcessEndSubPath = stubEndSubPath, clipMode = PH_MODE_DRAW_CLIP.
     *  DrawPath.c's DrawHandler provides pDrawPixel (direct set) and
     *  pDrawLine (LineUtils_ProcessLine + DrawLine.c's Bresenham). */
    private static final class Drawer extends PathHandler {

        final PixelConsumer out;

        /* SETUP_BRESENHAM output:
         * [startX, startY, steps, error, errmajor, bumpmajormask,
         *  errminor, bumpminormask] */
        private final int[] bres = new int[8];

        Drawer(int xMin, int yMin, int xMax, int yMax, boolean strokePure, PixelConsumer out) {
            super(xMin, yMin, xMax, yMax, strokePure);
            this.out = out;
        }

        @Override
        boolean drawClip() {
            return true;
        }

        @Override
        void processEndSubPath() {
            /* stubEndSubPath */
        }

        /* ====================== ProcessFixedLine ====================== */

        @Override
        void processFixedLine(int x1, int y1, int x2, int y2,
                              boolean checkBounds, boolean endSubPath) {
            /* Segment fitting in a box (X,Y),(X+MDP_MULT,Y+MDP_MULT) */
            int c = ((x1 ^ x2) | (y1 ^ y2));
            int rx1, ry1, rx2, ry2;
            if ((c & MDP_W_MASK) == 0) {
                if (c == 0) {
                    processPoint(x1 + MDP_HALF_MULT, y1 + MDP_HALF_MULT, checkBounds);
                }
                return;
            }

            if (x1 == x2 || y1 == y2) {
                rx1 = x1 + MDP_HALF_MULT;
                rx2 = x2 + MDP_HALF_MULT;
                ry1 = y1 + MDP_HALF_MULT;
                ry2 = y2 + MDP_HALF_MULT;
            } else {
                int dx = x2 - x1;
                int dy = y2 - y1;

                int fx1 = x1 & MDP_W_MASK;
                int fy1 = y1 & MDP_W_MASK;
                int fx2 = x2 & MDP_W_MASK;
                int fy2 = y2 & MDP_W_MASK;

                /* First endpoint: snap to the pixel boundary crossed in
                 * the segment's direction */
                if (fx1 == x1 || fy1 == y1) {
                    rx1 = x1 + MDP_HALF_MULT;
                    ry1 = y1 + MDP_HALF_MULT;
                } else {
                    int bx1 = (x1 < x2) ? fx1 + MDP_MULT : fx1;
                    int by1 = (y1 < y2) ? fy1 + MDP_MULT : fy1;

                    int cross = y1 + ((bx1 - x1) * dy) / dx;
                    if (cross >= fy1 && cross <= fy1 + MDP_MULT) {
                        rx1 = bx1;
                        ry1 = cross + MDP_HALF_MULT;
                    } else {
                        cross = x1 + ((by1 - y1) * dx) / dy;
                        rx1 = cross + MDP_HALF_MULT;
                        ry1 = by1;
                    }
                }

                /* Second endpoint, reversed direction */
                if (fx2 == x2 || fy2 == y2) {
                    rx2 = x2 + MDP_HALF_MULT;
                    ry2 = y2 + MDP_HALF_MULT;
                } else {
                    int bx2 = (x1 > x2) ? fx2 + MDP_MULT : fx2;
                    int by2 = (y1 > y2) ? fy2 + MDP_MULT : fy2;

                    int cross = y2 + ((bx2 - x2) * dy) / dx;
                    if (cross >= fy2 && cross <= fy2 + MDP_MULT) {
                        rx2 = bx2;
                        ry2 = cross + MDP_HALF_MULT;
                    } else {
                        cross = x2 + ((by2 - y2) * dx) / dy;
                        rx2 = cross + MDP_HALF_MULT;
                        ry2 = by2;
                    }
                }
            }

            processLinePixels(rx1, ry1, rx2, ry2, checkBounds);
        }

        /* PROCESS_POINT */
        private void processPoint(int fX, int fY, boolean checkBounds) {
            int x = fX >> MDP_PREC;
            int y = fY >> MDP_PREC;
            if (checkBounds
                    && (yMin > y || yMax <= y || xMin > x || xMax <= x)) {
                return;
            }
            int[] pi = pixelInfo;
            if (pi[0] == 0) {
                pi[0] = 1;
                pi[1] = x;
                pi[2] = y;
                pi[3] = x;
                pi[4] = y;
                out.pixel(x, y);
            } else if ((x != pi[3] || y != pi[4]) && (x != pi[1] || y != pi[2])) {
                out.pixel(x, y);
                pi[3] = x;
                pi[4] = y;
            }
        }

        /* PROCESS_LINE */
        private void processLinePixels(int fX0, int fY0, int fX1, int fY1,
                                       boolean checkBounds) {
            int x0 = fX0 >> MDP_PREC;
            int y0 = fY0 >> MDP_PREC;
            int x1 = fX1 >> MDP_PREC;
            int y1 = fY1 >> MDP_PREC;
            int res;

            if (checkBounds) {
                float lxMin = xMinf + 0.5f;
                float lyMin = yMinf + 0.5f;
                float lxMax = xMaxf + 0.5f;
                float lyMax = yMaxf + 0.5f;
                int[] c = ic;

                c[0] = y0; c[1] = x0;
                res = testAndClipIF(lyMin, lyMax, c, y1, x1);
                if (res == CRES_INVISIBLE) return;
                y0 = c[0]; x0 = c[1];

                c[0] = y1; c[1] = x1;
                res = testAndClipIF(lyMin, lyMax, c, y0, x0);
                if (res == CRES_INVISIBLE) return;
                y1 = c[0]; x1 = c[1];

                c[0] = x0; c[1] = y0;
                res = testAndClipIF(lxMin, lxMax, c, x1, y1);
                if (res == CRES_INVISIBLE) return;
                x0 = c[0]; y0 = c[1];

                c[0] = x1; c[1] = y1;
                res = testAndClipIF(lxMin, lxMax, c, x0, y0);
                if (res == CRES_INVISIBLE) return;
                x1 = c[0]; y1 = c[1];
            }

            int[] pi = pixelInfo;

            /* Lines fitting on a single pixel */
            if (((x0 ^ x1) | (y0 ^ y1)) == 0) {
                if (pi[0] == 0) {
                    pi[0] = 1;
                    pi[1] = x0;
                    pi[2] = y0;
                    pi[3] = x0;
                    pi[4] = y0;
                    out.pixel(x0, y0);
                } else if ((x0 != pi[3] || y0 != pi[4]) && (x0 != pi[1] || y0 != pi[2])) {
                    out.pixel(x0, y0);
                    pi[3] = x0;
                    pi[4] = y0;
                }
                return;
            }

            if (pi[0] != 0
                    && ((pi[1] == x0 && pi[2] == y0) || (pi[3] == x0 && pi[4] == y0))) {
                out.pixel(x0, y0);
            }

            drawLine(x0, y0, x1, y1);

            if (pi[0] == 0) {
                pi[0] = 1;
                pi[1] = x0;
                pi[2] = y0;
                pi[3] = x0;
                pi[4] = y0;
            }

            /* Re-set of the last pixel if it was already set by the
             * previous segments (XOR semantics kept as-is, no effect with
             * an opaque color) */
            if ((pi[1] == x1 && pi[2] == y1) || (pi[3] == x1 && pi[4] == y1)) {
                out.pixel(x1, y1);
            }
            pi[3] = x1;
            pi[4] = y1;
        }

        /* ============ LineUtils_ProcessLine, bounds = the clip =========== */

        private void drawLine(int x1, int y1, int x2, int y2) {
            if (y1 == y2) {
                if (y1 >= yMin && y1 < yMax) {
                    int tx1, tx2;
                    if (x1 < x2) {
                        tx1 = x1;
                        tx2 = x2;
                    } else {
                        tx1 = x2;
                        tx2 = x1;
                    }
                    if (++tx2 < tx1) --tx2; /* integer overflow */
                    if (tx1 < xMin) tx1 = xMin;
                    if (tx2 > xMax) tx2 = xMax;
                    if (tx1 < tx2) {
                        plotLine(tx1, y1, tx2 - tx1, 0,
                                BUMP_POS_PIXEL, 0, BUMP_NOOP, 0);
                    }
                }
            } else if (x1 == x2) {
                if (x1 >= xMin && x1 < xMax) {
                    int ty1, ty2;
                    if (y1 < y2) {
                        ty1 = y1;
                        ty2 = y2;
                    } else {
                        ty1 = y2;
                        ty2 = y1;
                    }
                    if (++ty2 < ty1) --ty2; /* integer overflow */
                    if (ty1 < yMin) ty1 = yMin;
                    if (ty2 > yMax) ty2 = yMax;
                    if (ty1 < ty2) {
                        plotLine(x1, ty1, ty2 - ty1, 0,
                                BUMP_POS_SCAN, 0, BUMP_NOOP, 0);
                    }
                }
            } else {
                int[] o = bres;
                boolean ok;
                if (overflowsSmall(x1) || overflowsSmall(y1)
                        || overflowsSmall(x2) || overflowsSmall(y2)) {
                    ok = setupBresenhamBig(x1, y1, x2, y2, 0, o);
                } else {
                    ok = setupBresenhamSmall(x1, y1, x2, y2, 0, o);
                }
                if (ok) {
                    plotLine(o[0], o[1], o[2], o[3], o[5], o[4], o[7], o[6]);
                }
            }
        }

        /* DEFINE_SOLID_DRAWLINE of LoopMacros.h, strides replaced by (x, y)
         * increments; InitBumps: the minor bump INCLUDES the major one */
        private void plotLine(int x, int y, int steps, int error,
                              int bumpmajormask, int errmajor,
                              int bumpminormask, int errminor) {
            int majDx = 0, majDy = 0;
            if ((bumpmajormask & BUMP_POS_PIXEL) != 0) {
                majDx = 1;
            } else if ((bumpmajormask & BUMP_NEG_PIXEL) != 0) {
                majDx = -1;
            } else if ((bumpmajormask & BUMP_POS_SCAN) != 0) {
                majDy = 1;
            } else {
                majDy = -1;
            }
            int minDx = 0, minDy = 0;
            if ((bumpminormask & BUMP_POS_PIXEL) != 0) {
                minDx = 1;
            } else if ((bumpminormask & BUMP_NEG_PIXEL) != 0) {
                minDx = -1;
            } else if ((bumpminormask & BUMP_POS_SCAN) != 0) {
                minDy = 1;
            } else if ((bumpminormask & BUMP_NEG_SCAN) != 0) {
                minDy = -1;
            }
            minDx += majDx;
            minDy += majDy;

            if (errmajor == 0) {
                do {
                    out.pixel(x, y);
                    x += majDx;
                    y += majDy;
                } while (--steps > 0);
            } else {
                do {
                    out.pixel(x, y);
                    if (error < 0) {
                        x += majDx;
                        y += majDy;
                        error += errmajor;
                    } else {
                        x += minDx;
                        y += minDy;
                        error -= errminor;
                    }
                } while (--steps > 0);
            }
        }

        /* ==================== DrawLine.c's Bresenham ===================== */

        private static boolean overflowsSmall(int v) {
            return v != ((v << 17) >> 17);
        }

        private static boolean overflowsBig(int v) {
            return v != ((v << 2) >> 2);
        }

        private static int outcode(int x, int y, int xmin, int ymin, int xmax, int ymax) {
            return ((y < ymin) ? OUTCODE_TOP : ((y > ymax) ? OUTCODE_BOTTOM : 0))
                    | ((x < xmin) ? OUTCODE_LEFT : ((x > xmax) ? OUTCODE_RIGHT : 0));
        }

        /* SETUP_BRESENHAM instantiated with CALC_TYPE = jint (the C
         * instantiates the same macro twice: the int overflows of
         * xsteps/ysteps are part of this instance's semantics) */
        private boolean setupBresenhamSmall(int origX1, int origY1, int origX2, int origY2,
                                            int shorten, int[] o) {
            int x1 = origX1, y1 = origY1, x2 = origX2, y2 = origY2;
            int dx, dy, ax, ay;
            int cxmin, cymin, cxmax, cymax;
            int outcode1, outcode2;
            boolean xmajor;
            int errminor, errmajor;
            int error;
            int steps;

            dx = x2 - x1;
            dy = y2 - y1;
            ax = (dx < 0) ? -dx : dx;
            ay = (dy < 0) ? -dy : dy;

            cxmin = xMin;
            cymin = yMin;
            cxmax = xMax - 1;
            cymax = yMax - 1;
            xmajor = (ax >= ay);

            outcode1 = outcode(x1, y1, cxmin, cymin, cxmax, cymax);
            outcode2 = outcode(x2, y2, cxmin, cymin, cxmax, cymax);
            while ((outcode1 | outcode2) != 0) {
                int xsteps, ysteps;
                if ((outcode1 & outcode2) != 0) {
                    return false;
                }
                if (outcode1 != 0) {
                    if ((outcode1 & (OUTCODE_TOP | OUTCODE_BOTTOM)) != 0) {
                        if ((outcode1 & OUTCODE_TOP) != 0) {
                            y1 = cymin;
                        } else {
                            y1 = cymax;
                        }
                        ysteps = y1 - origY1;
                        if (ysteps < 0) {
                            ysteps = -ysteps;
                        }
                        xsteps = 2 * ysteps * ax + ay;
                        if (xmajor) {
                            xsteps += ay - ax - 1;
                        }
                        xsteps = xsteps / (2 * ay);
                        if (dx < 0) {
                            xsteps = -xsteps;
                        }
                        x1 = origX1 + xsteps;
                    } else if ((outcode1 & (OUTCODE_LEFT | OUTCODE_RIGHT)) != 0) {
                        if ((outcode1 & OUTCODE_LEFT) != 0) {
                            x1 = cxmin;
                        } else {
                            x1 = cxmax;
                        }
                        xsteps = x1 - origX1;
                        if (xsteps < 0) {
                            xsteps = -xsteps;
                        }
                        ysteps = 2 * xsteps * ay + ax;
                        if (!xmajor) {
                            ysteps += ax - ay - 1;
                        }
                        ysteps = ysteps / (2 * ax);
                        if (dy < 0) {
                            ysteps = -ysteps;
                        }
                        y1 = origY1 + ysteps;
                    }
                    outcode1 = outcode(x1, y1, cxmin, cymin, cxmax, cymax);
                } else {
                    if ((outcode2 & (OUTCODE_TOP | OUTCODE_BOTTOM)) != 0) {
                        if ((outcode2 & OUTCODE_TOP) != 0) {
                            y2 = cymin;
                        } else {
                            y2 = cymax;
                        }
                        ysteps = y2 - origY2;
                        if (ysteps < 0) {
                            ysteps = -ysteps;
                        }
                        xsteps = 2 * ysteps * ax + ay;
                        if (xmajor) {
                            xsteps += ay - ax;
                        } else {
                            xsteps -= 1;
                        }
                        xsteps = xsteps / (2 * ay);
                        if (dx > 0) {
                            xsteps = -xsteps;
                        }
                        x2 = origX2 + xsteps;
                    } else if ((outcode2 & (OUTCODE_LEFT | OUTCODE_RIGHT)) != 0) {
                        if ((outcode2 & OUTCODE_LEFT) != 0) {
                            x2 = cxmin;
                        } else {
                            x2 = cxmax;
                        }
                        xsteps = x2 - origX2;
                        if (xsteps < 0) {
                            xsteps = -xsteps;
                        }
                        ysteps = 2 * xsteps * ay + ax;
                        if (xmajor) {
                            ysteps -= 1;
                        } else {
                            ysteps += ax - ay;
                        }
                        ysteps = ysteps / (2 * ax);
                        if (dy > 0) {
                            ysteps = -ysteps;
                        }
                        y2 = origY2 + ysteps;
                    }
                    outcode2 = outcode(x2, y2, cxmin, cymin, cxmax, cymax);
                }
            }

            int bumpmajormask, bumpminormask;
            if (xmajor) {
                errmajor = ay * 2;
                errminor = ax * 2;
                bumpmajormask = (dx < 0) ? BUMP_NEG_PIXEL : BUMP_POS_PIXEL;
                bumpminormask = (dy < 0) ? BUMP_NEG_SCAN : BUMP_POS_SCAN;
                ax = -ax; /* clipping adjustment below */
                steps = x2 - x1;
                if (x2 != origX2) {
                    shorten = 0;
                }
            } else {
                errmajor = ax * 2;
                errminor = ay * 2;
                bumpmajormask = (dy < 0) ? BUMP_NEG_SCAN : BUMP_POS_SCAN;
                bumpminormask = (dx < 0) ? BUMP_NEG_PIXEL : BUMP_POS_PIXEL;
                ay = -ay; /* clipping adjustment below */
                steps = y2 - y1;
                if (y2 != origY2) {
                    shorten = 0;
                }
            }
            if ((steps = ((steps >= 0) ? steps : -steps) + 1 - shorten) == 0) {
                return false;
            }
            error = -(errminor / 2);
            if (y1 != origY1) {
                int ysteps = y1 - origY1;
                if (ysteps < 0) {
                    ysteps = -ysteps;
                }
                error += ysteps * ax * 2;
            }
            if (x1 != origX1) {
                int xsteps = x1 - origX1;
                if (xsteps < 0) {
                    xsteps = -xsteps;
                }
                error += xsteps * ay * 2;
            }
            error += errmajor;
            errminor -= errmajor;

            o[0] = x1;
            o[1] = y1;
            o[2] = steps;
            o[3] = error;
            o[4] = errmajor;
            o[5] = bumpmajormask;
            o[6] = errminor;
            o[7] = bumpminormask;
            return true;
        }

        /* LineUtils_SetupBresenhamBig: pre-clip to +/- 30 bits in double then
         * SETUP_BRESENHAM instantiated with CALC_TYPE = jlong */
        private boolean setupBresenhamBig(int px1, int py1, int px2, int py2,
                                          int shorten, int[] o) {
            if (overflowsBig(px1) || overflowsBig(py1)
                    || overflowsBig(px2) || overflowsBig(py2)) {
                double x1d = px1;
                double y1d = py1;
                double x2d = px2;
                double y2d = py2;
                double dxd = x2d - x1d;
                double dyd = y2d - y1d;
                if (px1 < BIG_MIN) {
                    y1d = py1 + (BIG_MIN - px1) * dyd / dxd;
                    x1d = BIG_MIN;
                } else if (px1 > BIG_MAX) {
                    y1d = py1 - (px1 - BIG_MAX) * dyd / dxd;
                    x1d = BIG_MAX;
                }
                if (y1d < BIG_MIN) {
                    x1d = px1 + (BIG_MIN - py1) * dxd / dyd;
                    y1d = BIG_MIN;
                } else if (y1d > BIG_MAX) {
                    x1d = px1 - (py1 - BIG_MAX) * dxd / dyd;
                    y1d = BIG_MAX;
                }
                if (px2 < BIG_MIN) {
                    y2d = py2 + (BIG_MIN - px2) * dyd / dxd;
                    x2d = BIG_MIN;
                } else if (px2 > BIG_MAX) {
                    y2d = py2 - (px2 - BIG_MAX) * dyd / dxd;
                    x2d = BIG_MAX;
                }
                if (y2d < BIG_MIN) {
                    x2d = px2 + (BIG_MIN - py2) * dxd / dyd;
                    y2d = BIG_MIN;
                } else if (y2d > BIG_MAX) {
                    x2d = px2 - (py2 - BIG_MAX) * dxd / dyd;
                    y2d = BIG_MAX;
                }
                px1 = (int) x1d;
                py1 = (int) y1d;
                px2 = (int) x2d;
                py2 = (int) y2d;
            }

            int origX1 = px1, origY1 = py1, origX2 = px2, origY2 = py2;
            int x1 = origX1, y1 = origY1, x2 = origX2, y2 = origY2;
            int dx, dy, ax, ay;
            int cxmin, cymin, cxmax, cymax;
            int outcode1, outcode2;
            boolean xmajor;
            int errminor, errmajor;
            int error;
            int steps;

            dx = x2 - x1;
            dy = y2 - y1;
            ax = (dx < 0) ? -dx : dx;
            ay = (dy < 0) ? -dy : dy;

            cxmin = xMin;
            cymin = yMin;
            cxmax = xMax - 1;
            cymax = yMax - 1;
            xmajor = (ax >= ay);

            outcode1 = outcode(x1, y1, cxmin, cymin, cxmax, cymax);
            outcode2 = outcode(x2, y2, cxmin, cymin, cxmax, cymax);
            while ((outcode1 | outcode2) != 0) {
                long xsteps, ysteps;
                if ((outcode1 & outcode2) != 0) {
                    return false;
                }
                if (outcode1 != 0) {
                    if ((outcode1 & (OUTCODE_TOP | OUTCODE_BOTTOM)) != 0) {
                        if ((outcode1 & OUTCODE_TOP) != 0) {
                            y1 = cymin;
                        } else {
                            y1 = cymax;
                        }
                        ysteps = y1 - origY1;
                        if (ysteps < 0) {
                            ysteps = -ysteps;
                        }
                        xsteps = 2 * ysteps * ax + ay;
                        if (xmajor) {
                            xsteps += ay - ax - 1;
                        }
                        xsteps = xsteps / (2 * ay);
                        if (dx < 0) {
                            xsteps = -xsteps;
                        }
                        x1 = origX1 + (int) xsteps;
                    } else if ((outcode1 & (OUTCODE_LEFT | OUTCODE_RIGHT)) != 0) {
                        if ((outcode1 & OUTCODE_LEFT) != 0) {
                            x1 = cxmin;
                        } else {
                            x1 = cxmax;
                        }
                        xsteps = x1 - origX1;
                        if (xsteps < 0) {
                            xsteps = -xsteps;
                        }
                        ysteps = 2 * xsteps * ay + ax;
                        if (!xmajor) {
                            ysteps += ax - ay - 1;
                        }
                        ysteps = ysteps / (2 * ax);
                        if (dy < 0) {
                            ysteps = -ysteps;
                        }
                        y1 = origY1 + (int) ysteps;
                    }
                    outcode1 = outcode(x1, y1, cxmin, cymin, cxmax, cymax);
                } else {
                    if ((outcode2 & (OUTCODE_TOP | OUTCODE_BOTTOM)) != 0) {
                        if ((outcode2 & OUTCODE_TOP) != 0) {
                            y2 = cymin;
                        } else {
                            y2 = cymax;
                        }
                        ysteps = y2 - origY2;
                        if (ysteps < 0) {
                            ysteps = -ysteps;
                        }
                        xsteps = 2 * ysteps * ax + ay;
                        if (xmajor) {
                            xsteps += ay - ax;
                        } else {
                            xsteps -= 1;
                        }
                        xsteps = xsteps / (2 * ay);
                        if (dx > 0) {
                            xsteps = -xsteps;
                        }
                        x2 = origX2 + (int) xsteps;
                    } else if ((outcode2 & (OUTCODE_LEFT | OUTCODE_RIGHT)) != 0) {
                        if ((outcode2 & OUTCODE_LEFT) != 0) {
                            x2 = cxmin;
                        } else {
                            x2 = cxmax;
                        }
                        xsteps = x2 - origX2;
                        if (xsteps < 0) {
                            xsteps = -xsteps;
                        }
                        ysteps = 2 * xsteps * ay + ax;
                        if (xmajor) {
                            ysteps -= 1;
                        } else {
                            ysteps += ax - ay;
                        }
                        ysteps = ysteps / (2 * ax);
                        if (dy > 0) {
                            ysteps = -ysteps;
                        }
                        y2 = origY2 + (int) ysteps;
                    }
                    outcode2 = outcode(x2, y2, cxmin, cymin, cxmax, cymax);
                }
            }

            int bumpmajormask, bumpminormask;
            if (xmajor) {
                errmajor = ay * 2;
                errminor = ax * 2;
                bumpmajormask = (dx < 0) ? BUMP_NEG_PIXEL : BUMP_POS_PIXEL;
                bumpminormask = (dy < 0) ? BUMP_NEG_SCAN : BUMP_POS_SCAN;
                ax = -ax; /* clipping adjustment below */
                steps = x2 - x1;
                if (x2 != origX2) {
                    shorten = 0;
                }
            } else {
                errmajor = ax * 2;
                errminor = ay * 2;
                bumpmajormask = (dy < 0) ? BUMP_NEG_SCAN : BUMP_POS_SCAN;
                bumpminormask = (dx < 0) ? BUMP_NEG_PIXEL : BUMP_POS_PIXEL;
                ay = -ay; /* clipping adjustment below */
                steps = y2 - y1;
                if (y2 != origY2) {
                    shorten = 0;
                }
            }
            if ((steps = ((steps >= 0) ? steps : -steps) + 1 - shorten) == 0) {
                return false;
            }
            error = -(errminor / 2);
            if (y1 != origY1) {
                int ysteps = y1 - origY1;
                if (ysteps < 0) {
                    ysteps = -ysteps;
                }
                error += ysteps * ax * 2;
            }
            if (x1 != origX1) {
                int xsteps = x1 - origX1;
                if (xsteps < 0) {
                    xsteps = -xsteps;
                }
                error += xsteps * ay * 2;
            }
            error += errmajor;
            errminor -= errmajor;

            o[0] = x1;
            o[1] = y1;
            o[2] = steps;
            o[3] = error;
            o[4] = errmajor;
            o[5] = bumpmajormask;
            o[6] = errminor;
            o[7] = bumpminormask;
            return true;
        }
    }

    /* ================= CLIP: ShapeSpanIterator + Region ================== */

    /* ShapeSpanIterator.c */
    private static final int SSI_SUBDIVIDE_MAX = 10;
    private static final float SSI_MAX_FLAT_SQ = 1.0f * 1.0f;
    private static final int SSI_ERRSTEP_MAX = 0x7fffffff;
    private static final int SSI_GROW_SIZE = 20;

    /** FRACTTOJINT: the float argument is promoted to double by the
     *  multiplication with (double) ERRSTEP_MAX. */
    private static int fractToJint(double f) {
        return (int) (f * (double) SSI_ERRSTEP_MAX);
    }

    /** Rasterization of the Region clip (complex setClip(Shape)): w*h mask, 0 or 0xFF. */
    public static byte[] clipRegionMask(Shape s, AffineTransform tx, int w, int h) {
        return clipRegionMask(s, tx, w, h, false);
    }

    /** SunGraphics2D's setClip + validateCompClip, devClip = [0,w) x [0,h):
     *  usrClip = transformShape(s); Rectangle2D -> devClip.getIntersection
     *  (Region.clipRound); otherwise ShapeSpanIterator from getFillSSI then
     *  Region.getInstance(pathbox, sr). strokePure = VALUE_STROKE_PURE hint;
     *  getFillSSI gives adjust = !strokePure (BasicStroke stroke), so the
     *  default hint normalizes points to the sub-pixel (0.25, 0.25). */
    public static byte[] clipRegionMask(Shape s, AffineTransform tx, int w, int h,
                                        boolean strokePure) {
        byte[] mask = new byte[w * h];
        if (s == null) {
            /* setClip(null): clipRegion = the whole devClip */
            Arrays.fill(mask, (byte) 0xFF);
            return mask;
        }
        Shape usrClip = clipTransformShape(s, tx);
        if (usrClip instanceof java.awt.Rectangle) {
            /* Region.getIntersection(Rectangle): direct integer bounds */
            java.awt.Rectangle r = (java.awt.Rectangle) usrClip;
            maskRect(mask, w, h, r.x, r.y,
                    regionDimAdd(r.x, r.width), regionDimAdd(r.y, r.height));
            return mask;
        }
        if (usrClip instanceof java.awt.geom.Rectangle2D) {
            /* Region.getIntersectionXYXY(double...): NaN -> empty region */
            java.awt.geom.Rectangle2D r = (java.awt.geom.Rectangle2D) usrClip;
            double rlox = r.getMinX(), rloy = r.getMinY();
            double rhix = r.getMaxX(), rhiy = r.getMaxY();
            if (Double.isNaN(rlox) || Double.isNaN(rloy)
                    || Double.isNaN(rhix) || Double.isNaN(rhiy)) {
                return mask;
            }
            maskRect(mask, w, h, regionClipRound(rlox), regionClipRound(rloy),
                    regionClipRound(rhix), regionClipRound(rhiy));
            return mask;
        }
        ClipSpanIterator sr = new ClipSpanIterator(!strokePure);
        sr.setOutputAreaXYXY(0, 0, w, h);
        sr.appendPath(usrClip.getPathIterator(null));
        int[] box = new int[4];
        sr.getPathBox(box);
        /* Region.getInstance(box, sr): appendSpan re-clips each span to the
         * pathbox (bounds of the built Region). */
        int[] span = new int[4];
        while (sr.nextSpan(span)) {
            int x0 = Math.max(span[0], box[0]);
            int y0 = Math.max(span[1], box[1]);
            int x1 = Math.min(span[2], box[2]);
            int y1 = Math.min(span[3], box[3]);
            for (int y = y0; y < y1; y++) {
                int base = y * w;
                for (int x = x0; x < x1; x++) {
                    mask[base + x] = (byte) 0xFF;
                }
            }
        }
        return mask;
    }

    private static void maskRect(byte[] mask, int w, int h,
                                 int lox, int loy, int hix, int hiy) {
        if (lox < 0) lox = 0;
        if (loy < 0) loy = 0;
        if (hix > w) hix = w;
        if (hiy > h) hiy = h;
        for (int y = loy; y < hiy; y++) {
            int base = y * w;
            for (int x = lox; x < hix; x++) {
                mask[base + x] = (byte) 0xFF;
            }
        }
    }

    /** Region.clipRound: round to nearest in DOUBLE, ties toward minus
     *  infinity, saturated at the int bounds. */
    private static int regionClipRound(double coordinate) {
        double newv = coordinate - 0.5;
        if (newv < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        if (newv > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) Math.ceil(newv);
    }

    /** Region.dimAdd. */
    private static int regionDimAdd(int start, int dim) {
        if (dim <= 0) return start;
        if ((dim += start) < start) return Integer.MAX_VALUE;
        return dim;
    }

    /** SunGraphics2D.transformShape applied by setClip: the class of the
     *  result decides the validateCompClip branch (Rectangle2D stays
     *  Rectangle2D under a rectilinear transform). */
    private static Shape clipTransformShape(Shape s, AffineTransform tx) {
        if (tx == null || tx.isIdentity()) {
            /* TRANSFORM_ISIDENT: transformShape(0, 0, s) = clone */
            return s;
        }
        double dx = tx.getTranslateX();
        double dy = tx.getTranslateY();
        if ((tx.getType() & ~AffineTransform.TYPE_TRANSLATION) == 0
                && dx == (double) (int) dx && dy == (double) (int) dy) {
            /* TRANSFORM_INT_TRANSLATE: transformShape(transX, transY, s) */
            int itx = (int) dx;
            int ity = (int) dy;
            if (s instanceof java.awt.Rectangle) {
                java.awt.Rectangle r = s.getBounds();
                r.translate(itx, ity);
                return r;
            }
            if (s instanceof java.awt.geom.Rectangle2D) {
                java.awt.geom.Rectangle2D rect = (java.awt.geom.Rectangle2D) s;
                return new java.awt.geom.Rectangle2D.Double(rect.getX() + itx,
                        rect.getY() + ity, rect.getWidth(), rect.getHeight());
            }
            return AffineTransform.getTranslateInstance(itx, ity)
                    .createTransformedShape(s);
        }
        /* transformState > TRANSFORM_INT_TRANSLATE: transformShape(tx, s) */
        if (s instanceof java.awt.geom.Rectangle2D
                && (tx.getType() & (AffineTransform.TYPE_GENERAL_TRANSFORM
                        | AffineTransform.TYPE_GENERAL_ROTATION)) == 0) {
            java.awt.geom.Rectangle2D rect = (java.awt.geom.Rectangle2D) s;
            double[] matrix = new double[4];
            matrix[0] = rect.getX();
            matrix[1] = rect.getY();
            matrix[2] = matrix[0] + rect.getWidth();
            matrix[3] = matrix[1] + rect.getHeight();
            tx.transform(matrix, 0, matrix, 0, 2);
            /* fixRectangleOrientation */
            if (rect.getWidth() > 0 != (matrix[2] - matrix[0] > 0)) {
                double t = matrix[0];
                matrix[0] = matrix[2];
                matrix[2] = t;
            }
            if (rect.getHeight() > 0 != (matrix[3] - matrix[1] > 0)) {
                double t = matrix[1];
                matrix[1] = matrix[3];
                matrix[3] = t;
            }
            return new java.awt.geom.Rectangle2D.Double(matrix[0], matrix[1],
                    matrix[2] - matrix[0], matrix[3] - matrix[1]);
        }
        return tx.createTransformedShape(s);
    }

    /** segmentData of ShapeSpanIterator.c. */
    private static final class ClipSegment {
        int curx;
        int cury;
        int lasty;
        int error;
        int bumpx;
        int bumperr;
        byte windDir;
    }

    /** pathData and functions of ShapeSpanIterator.c, restricted to the
     *  path the clip takes: setNormalize + setOutputAreaXYXY + appendPath
     *  (addSegment/pathDone) + nextSpan/getPathBox. */
    private static final class ClipSpanIterator {
        final boolean adjust;
        boolean evenodd;
        boolean spanStarted;

        int lox;
        int loy;
        int hix;
        int hiy;

        float curx;
        float cury;
        float movx;
        float movy;
        float adjx;
        float adjy;

        boolean first = true;
        float pathlox;
        float pathloy;
        float pathhix;
        float pathhiy;

        ClipSegment[] segments;
        int numSegments;
        int segmentsSize;

        int lowSegment;
        int curSegment;
        int hiSegment;
        ClipSegment[] segmentTable;

        ClipSpanIterator(boolean adjust) {
            this.adjust = adjust;
        }

        void setOutputAreaXYXY(int lox, int loy, int hix, int hiy) {
            this.lox = lox;
            this.loy = loy;
            this.hix = hix;
            this.hiy = hiy;
        }

        /** appendPath of ShapeSpanIterator.java: currentSegment(float[6])
         *  casts each double coordinate to float after the transform. */
        void appendPath(PathIterator pi) {
            float[] coords = new float[6];
            evenodd = (pi.getWindingRule() == PathIterator.WIND_EVEN_ODD);
            while (!pi.isDone()) {
                switch (pi.currentSegment(coords)) {
                    case PathIterator.SEG_MOVETO:
                        moveTo(coords[0], coords[1]);
                        break;
                    case PathIterator.SEG_LINETO:
                        lineTo(coords[0], coords[1]);
                        break;
                    case PathIterator.SEG_QUADTO:
                        quadTo(coords[0], coords[1], coords[2], coords[3]);
                        break;
                    case PathIterator.SEG_CUBICTO:
                        cubicTo(coords[0], coords[1], coords[2], coords[3],
                                coords[4], coords[5]);
                        break;
                    default:
                        handleClose();
                        break;
                }
                pi.next();
            }
            pathDone();
        }

        /* PDBOXPOINT */
        private void boxPoint(float x, float y) {
            if (first) {
                pathlox = pathhix = x;
                pathloy = pathhiy = y;
                first = false;
            } else {
                if (pathlox > x) pathlox = x;
                if (pathloy > y) pathloy = y;
                if (pathhix < x) pathhix = x;
                if (pathhiy < y) pathhiy = y;
            }
        }

        /* HANDLEMOVETO: ADJUST1 = _ADJUST with no additional code */
        void moveTo(float x0, float y0) {
            handleClose();
            if (adjust) {
                float newx = (float) Math.floor(x0 + 0.25f) + 0.25f;
                float newy = (float) Math.floor(y0 + 0.25f) + 0.25f;
                adjx = newx - x0;
                adjy = newy - y0;
                x0 = newx;
                y0 = newy;
            }
            movx = x0;
            movy = y0;
            boxPoint(x0, y0);
            curx = x0;
            cury = y0;
        }

        /* HANDLELINETO */
        void lineTo(float x1, float y1) {
            if (adjust) {
                float newx = (float) Math.floor(x1 + 0.25f) + 0.25f;
                float newy = (float) Math.floor(y1 + 0.25f) + 0.25f;
                adjx = newx - x1;
                adjy = newy - y1;
                x1 = newx;
                y1 = newy;
            }
            subdivideLine(0, curx, cury, x1, y1);
            boxPoint(x1, y1);
            curx = x1;
            cury = y1;
        }

        /* HANDLEQUADTO: ADJUST2 adjusts the control point by the average of
         * the two adjustments; the use of newadjy in the x1 line is
         * VERBATIM upstream. */
        void quadTo(float x1, float y1, float x2, float y2) {
            if (adjust) {
                float newx = (float) Math.floor(x2 + 0.25f) + 0.25f;
                float newy = (float) Math.floor(y2 + 0.25f) + 0.25f;
                float newadjx = newx - x2;
                float newadjy = newy - y2;
                x2 = newx;
                y2 = newy;
                x1 += (adjx + newadjy) / 2;
                y1 += (adjy + newadjy) / 2;
                adjx = newadjx;
                adjy = newadjy;
            }
            subdivideQuad(0, curx, cury, x1, y1, x2, y2);
            boxPoint(x1, y1);
            boxPoint(x2, y2);
            curx = x2;
            cury = y2;
        }

        /* HANDLECUBICTO: ADJUST3 keeps the tangents parallel */
        void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            if (adjust) {
                float newx = (float) Math.floor(x3 + 0.25f) + 0.25f;
                float newy = (float) Math.floor(y3 + 0.25f) + 0.25f;
                float newadjx = newx - x3;
                float newadjy = newy - y3;
                x3 = newx;
                y3 = newy;
                x1 += adjx;
                y1 += adjy;
                x2 += newadjx;
                y2 += newadjy;
                adjx = newadjx;
                adjy = newadjy;
            }
            subdivideCubic(0, curx, cury, x1, y1, x2, y2, x3, y3);
            boxPoint(x1, y1);
            boxPoint(x2, y2);
            boxPoint(x3, y3);
            curx = x3;
            cury = y3;
        }

        /* HANDLECLOSE */
        void handleClose() {
            if (curx != movx || cury != movy) {
                subdivideLine(0, curx, cury, movx, movy);
                curx = movx;
                cury = movy;
            }
        }

        /* HANDLEENDPATH */
        void pathDone() {
            handleClose();
        }

        /* ShapeSIGetPathBox: floating bbox of the path, NOT intersected with
         * the output area. */
        void getPathBox(int[] pathbox) {
            pathbox[0] = (int) Math.floor(pathlox);
            pathbox[1] = (int) Math.floor(pathloy);
            pathbox[2] = (int) Math.ceil(pathhix);
            pathbox[3] = (int) Math.ceil(pathhiy);
        }

        private void appendSegment(float x0, float y0, float x1, float y1) {
            byte windDir;
            if (y0 > y1) {
                float t;
                t = x0; x0 = x1; x1 = t;
                t = y0; y0 = y1; y1 = t;
                windDir = -1;
            } else {
                windDir = 1;
            }
            /* First HPC (horizontal center y + 0.5) crossed at the start. */
            int istarty = (int) Math.ceil(y0 - 0.5f);
            /* First HPC crossed after the end. */
            int ilasty = (int) Math.ceil(y1 - 0.5f);
            if (istarty >= ilasty || istarty >= hiy || ilasty <= loy) {
                return;
            }

            if (numSegments >= segmentsSize) {
                int newSize = segmentsSize + SSI_GROW_SIZE;
                ClipSegment[] newSegs = new ClipSegment[newSize];
                if (segments != null) {
                    System.arraycopy(segments, 0, newSegs, 0, segmentsSize);
                }
                segments = newSegs;
                segmentsSize = newSize;
            }

            float dx = x1 - x0;
            float dy = y1 - y0;
            float slope = dx / dy;

            float ystartbump = istarty + 0.5f - y0;
            x0 += ystartbump * dx / dy;
            /* Span inclusion is based on the vertical centers. */
            int istartx = (int) Math.ceil(x0 - 0.5f);
            int bumpx = (int) Math.floor(slope);
            int bumperr = fractToJint((double) slope - Math.floor(slope));
            int error = fractToJint(x0 - (istartx - 0.5f));

            ClipSegment seg = new ClipSegment();
            segments[numSegments++] = seg;
            seg.curx = istartx;
            seg.cury = istarty;
            seg.lasty = ilasty;
            seg.error = error;
            seg.bumpx = bumpx;
            seg.bumperr = bumperr;
            seg.windDir = windDir;
        }

        private void subdivideLine(int level, float x0, float y0,
                                   float x1, float y1) {
            float miny, maxy;
            float minx, maxx;
            if (x0 < x1) { minx = x0; maxx = x1; } else { minx = x1; maxx = x0; }
            if (y0 < y1) { miny = y0; maxy = y1; } else { miny = y1; maxy = y0; }

            if (maxy <= loy || miny >= hiy || minx >= hix) {
                return;
            }
            if (maxx <= lox) {
                appendSegment(maxx, y0, maxx, y1);
                return;
            }
            appendSegment(x0, y0, x1, y1);
        }

        private void subdivideQuad(int level, float x0, float y0,
                                   float x1, float y1, float x2, float y2) {
            float miny, maxy;
            float minx, maxx;
            /* minmax3 */
            if (x0 < x1) {
                if (x0 < x2) { minx = x0; maxx = (x1 < x2) ? x2 : x1; }
                else { maxx = x1; minx = x2; }
            } else {
                if (x0 < x2) { maxx = x2; minx = x1; }
                else { maxx = x0; minx = (x1 < x2) ? x1 : x2; }
            }
            if (y0 < y1) {
                if (y0 < y2) { miny = y0; maxy = (y1 < y2) ? y2 : y1; }
                else { maxy = y1; miny = y2; }
            } else {
                if (y0 < y2) { maxy = y2; miny = y1; }
                else { maxy = y0; miny = (y1 < y2) ? y1 : y2; }
            }

            if (maxy <= loy || miny >= hiy || minx >= hix) {
                return;
            }
            if (maxx <= lox) {
                appendSegment(maxx, y0, maxx, y2);
                return;
            }

            if (level < SSI_SUBDIVIDE_MAX) {
                if (ptSegDistSq(x0, y0, x2, y2, x1, y1) > SSI_MAX_FLAT_SQ) {
                    float cx1, cx2;
                    float cy1, cy2;

                    cx1 = (x0 + x1) / 2.0f;
                    cx2 = (x1 + x2) / 2.0f;
                    x1 = (cx1 + cx2) / 2.0f;

                    cy1 = (y0 + y1) / 2.0f;
                    cy2 = (y1 + y2) / 2.0f;
                    y1 = (cy1 + cy2) / 2.0f;

                    level++;
                    subdivideQuad(level, x0, y0, cx1, cy1, x1, y1);
                    subdivideQuad(level, x1, y1, cx2, cy2, x2, y2);
                    return;
                }
            }
            appendSegment(x0, y0, x2, y2);
        }

        private void subdivideCubic(int level, float x0, float y0,
                                    float x1, float y1, float x2, float y2,
                                    float x3, float y3) {
            float miny, maxy;
            float minx, maxx;
            /* minmax4 */
            if (x0 < x1) {
                if (x2 < x3) { maxx = (x1 < x3) ? x3 : x1; minx = (x0 < x2) ? x0 : x2; }
                else { maxx = (x1 < x2) ? x2 : x1; minx = (x0 < x3) ? x0 : x3; }
            } else {
                if (x2 < x3) { maxx = (x0 < x3) ? x3 : x0; minx = (x1 < x2) ? x1 : x2; }
                else { maxx = (x0 < x2) ? x2 : x0; minx = (x1 < x3) ? x1 : x3; }
            }
            if (y0 < y1) {
                if (y2 < y3) { maxy = (y1 < y3) ? y3 : y1; miny = (y0 < y2) ? y0 : y2; }
                else { maxy = (y1 < y2) ? y2 : y1; miny = (y0 < y3) ? y0 : y3; }
            } else {
                if (y2 < y3) { maxy = (y0 < y3) ? y3 : y0; miny = (y1 < y2) ? y1 : y2; }
                else { maxy = (y0 < y2) ? y2 : y0; miny = (y1 < y3) ? y1 : y3; }
            }

            if (maxy <= loy || miny >= hiy || minx >= hix) {
                return;
            }
            if (maxx <= lox) {
                appendSegment(maxx, y0, maxx, y3);
                return;
            }

            if (level < SSI_SUBDIVIDE_MAX) {
                if (ptSegDistSq(x0, y0, x3, y3, x1, y1) > SSI_MAX_FLAT_SQ
                        || ptSegDistSq(x0, y0, x3, y3, x2, y2) > SSI_MAX_FLAT_SQ) {
                    float ctrx, cx12, cx21;
                    float ctry, cy12, cy21;

                    ctrx = (x1 + x2) / 2.0f;
                    x1 = (x0 + x1) / 2.0f;
                    x2 = (x2 + x3) / 2.0f;
                    cx12 = (x1 + ctrx) / 2.0f;
                    cx21 = (ctrx + x2) / 2.0f;
                    ctrx = (cx12 + cx21) / 2.0f;

                    ctry = (y1 + y2) / 2.0f;
                    y1 = (y0 + y1) / 2.0f;
                    y2 = (y2 + y3) / 2.0f;
                    cy12 = (y1 + ctry) / 2.0f;
                    cy21 = (ctry + y2) / 2.0f;
                    ctry = (cy12 + cy21) / 2.0f;

                    level++;
                    subdivideCubic(level, x0, y0, x1, y1, cx12, cy12, ctrx, ctry);
                    subdivideCubic(level, ctrx, ctry, cx21, cy21, x2, y2, x3, y3);
                    return;
                }
            }
            appendSegment(x0, y0, x3, y3);
        }

        /** ptSegDistSq of ShapeSpanIterator.c: all in FLOAT (this is NOT
         *  the JDK's Line2D.ptSegDistSq, which is in double). */
        private static float ptSegDistSq(float x0, float y0, float x1, float y1,
                                         float px, float py) {
            float dotprod, projlenSq;

            x1 -= x0;
            y1 -= y0;
            px -= x0;
            py -= y0;
            dotprod = px * x1 + py * y1;
            if (dotprod <= 0.0) {
                projlenSq = 0.0f;
            } else {
                px = x1 - px;
                py = y1 - py;
                dotprod = px * x1 + py * y1;
                if (dotprod <= 0.0) {
                    projlenSq = 0.0f;
                } else {
                    projlenSq = dotprod * dotprod / (x1 * x1 + y1 * y1);
                }
            }
            return px * px + py * py - projlenSq;
        }

        /* initSegmentTable. The sortSegmentsByLeadingY comparator breaks
         * ties by (cury, curx, lasty); the remaining total equalities depend
         * on the C qsort (not stable): we keep the insertion order (stable
         * Java sort), behavior validated by the fuzz. */
        private void initSegmentTable() {
            spanStarted = true;
            ClipSegment[] table = new ClipSegment[numSegments];
            if (numSegments > 0) {
                System.arraycopy(segments, 0, table, 0, numSegments);
            }
            Arrays.sort(table, (seg1, seg2) -> {
                if (seg1.cury < seg2.cury) return -1;
                if (seg1.cury > seg2.cury) return 1;
                if (seg1.curx < seg2.curx) return -1;
                if (seg1.curx > seg2.curx) return 1;
                if (seg1.lasty < seg2.lasty) return -1;
                if (seg1.lasty > seg2.lasty) return 1;
                return 0;
            });
            segmentTable = table;

            /* Skip segments ending above the clip's top edge */
            int cur = 0;
            while (cur < numSegments && table[cur].lasty <= loy) {
                cur++;
            }
            lowSegment = curSegment = hiSegment = cur;

            /* The next action increments loy and loads the segments */
            loy--;
        }

        /* ShapeSINextSpan */
        boolean nextSpan(int[] spanbox) {
            int lo, cur, nw, hi;
            int num = numSegments;
            int x0, x1, y0, err;
            int loy;
            boolean ret = false;
            ClipSegment[] table;
            ClipSegment seg;

            if (!spanStarted) {
                initSegmentTable();
            }

            lo = lowSegment;
            cur = curSegment;
            hi = hiSegment;
            num = numSegments;
            loy = this.loy;
            table = segmentTable;

            while (lo < num) {
                if (cur < hi) {
                    seg = table[cur];
                    x0 = seg.curx;
                    if (x0 >= hix) {
                        cur = hi;
                        continue;
                    }
                    if (x0 < lox) {
                        x0 = lox;
                    }

                    if (evenodd) {
                        cur += 2;
                        if (cur <= hi) {
                            x1 = table[cur - 1].curx;
                        } else {
                            x1 = hix;
                        }
                    } else {
                        int wind = seg.windDir;
                        cur++;
                        while (true) {
                            if (cur >= hi) {
                                x1 = hix;
                                break;
                            }
                            seg = table[cur++];
                            wind += seg.windDir;
                            if (wind == 0) {
                                x1 = seg.curx;
                                break;
                            }
                        }
                    }

                    if (x1 > hix) {
                        x1 = hix;
                    }
                    if (x1 <= x0) {
                        continue;
                    }
                    spanbox[0] = x0;
                    spanbox[1] = loy;
                    spanbox[2] = x1;
                    spanbox[3] = loy + 1;
                    ret = true;
                    break;
                }

                if (++loy >= hiy) {
                    lo = cur = hi = num;
                    break;
                }

                /* Drop active segments ending above loy */
                cur = nw = hi;
                while (--cur >= lo) {
                    seg = table[cur];
                    if (seg.lasty > loy) {
                        table[--nw] = seg;
                    }
                }

                lo = nw;
                if (lo == hi && lo < num) {
                    /* Empty active list: jump to the start of the next
                     * batch, never going backwards (segments not Y-clipped). */
                    seg = table[lo];
                    if (loy < seg.cury) {
                        loy = seg.cury;
                    }
                }

                /* Accept new segments starting before loy */
                while (hi < num && table[hi].cury <= loy) {
                    hi++;
                }

                /* Advance each active segment's DDA and re-sort by x0 */
                for (cur = lo; cur < hi; cur++) {
                    seg = table[cur];

                    x0 = seg.curx;
                    y0 = seg.cury;
                    err = seg.error;
                    if (++y0 == loy) {
                        x0 += seg.bumpx;
                        err += seg.bumperr;
                        x0 -= (err >> 31);
                        err &= SSI_ERRSTEP_MAX;
                    } else {
                        /* Multi-row catch-up in jlong */
                        long steps = loy;
                        steps -= y0 - 1;
                        y0 = loy;
                        x0 += (int) (steps * seg.bumpx);
                        steps = err + (steps * seg.bumperr);
                        x0 += (int) (steps >> 31);
                        err = ((int) steps) & SSI_ERRSTEP_MAX;
                    }
                    seg.curx = x0;
                    seg.cury = y0;
                    seg.error = err;

                    /* Insertion sort, stable on x0 ties */
                    for (nw = cur; nw > lo; nw--) {
                        ClipSegment seg2 = table[nw - 1];
                        if (seg2.curx <= x0) {
                            break;
                        }
                        table[nw] = seg2;
                    }
                    table[nw] = seg;
                }
                cur = lo;
            }

            lowSegment = lo;
            hiSegment = hi;
            curSegment = cur;
            this.loy = loy;
            return ret;
        }
    }
}
