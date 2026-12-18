// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/Region.java sha256:2e55384ba8f0d5a0 [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/GlyphList.java sha256:fb66346a26042daf [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libfontmanager/freetypeScaler.c sha256:d9a3029ca65fee6c [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/AlphaMath.c sha256:44a1b36b76db4d10 [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/AlphaMacros.h sha256:e626bc7699e568b4 [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libawt/java2d/loops/ProcessPath.c sha256:18990a2fbde88875 [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/FontUtilities.java sha256:94bfdaf862f5c1fe [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/java2d/pipe/AAShapePipe.java sha256:be5fa637fd65debe [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/LinearGradientPaintContext.java sha256:f312cf90959569ac [nodiff: parts ported]
// PROVENANCE: home-grown GLUE. The software rasterizer that paints the
// PlantUML raster pipeline (-tpng) into a PortableImageTeaVM's int[],
// byte-identical to the JDK's Java2D (docs/formats.md, PNG).
//
// Extends the REAL java.awt.Graphics2D at javac time; at TeaVM link time this
// supertype is remapped onto our Graphics2D shim (mapPackageHierarchy). The
// class lives in a NON-remapped package (org.plantumlwasm.raster) so it is not
// mistaken for a java.awt.*.
//
// Architecture:
//   - transform/color/paint/stroke/clip state, like sun.java2d.SunGraphics2D;
//   - fill(Shape): the ported Marlin Renderer (analytic per-cell alpha
//     coverage) or, for rectangles and lines, the PgramAA fast path, then a
//     BYTE-EXACT fixed-point MaskFill blend (OpenJDK's native macro
//     DEFINE_ALPHA_MASKFILL, loops/AlphaMacros.h); with antialiasing off,
//     NoAAFill (the JDK's non-AA ProcessPath, clip included);
//   - draw(Shape): the outline from MarlinStroke (Marlin's Stroker and
//     Dasher), filled the same way; thin solid non-AA strokes through
//     NoAAFill.drawThin;
//   - drawString: FreeType glyphs as 8-bpp gray, unhinted with fractional
//     metrics on, hinted with them off; complex text through the JDK's
//     TextLayout chain; the circled-char path (UnusedSpace) draws a MONO
//     bitmap;
//   - GradientPaint and LinearGradientPaint: ports of the JDK's paint
//     contexts; any other Paint fails loudly (no producer in the pinned jar);
//   - shadows: BufferedImage.createGraphics() returns a RasterGraphics2D and
//     ConvolveOp runs the verbatim MlibConvMxN port (DriverShadowedG2d).
//
// Category: GLUE. Kept off the SVG path (pulled only if feature.format.png).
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

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.RenderingHints.Key;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.text.AttributedCharacterIterator;
import java.util.Map;

import org.teavm.interop.Address;

import org.plantumlwasm.bridge.FreetypeBridge;
import org.plantumlwasm.config.BuildConfig;
import org.plantumlwasm.shim.font.FontMetricsEmbed;
import org.plantumlwasm.shim.sun_font.ArabicShaping;

import net.sourceforge.plantuml.klimt.awt.PortableImage;

public final class RasterGraphics2D extends Graphics2D {

    private final PortableImage target;
    private final int W, H;

    private AffineTransform transform = new AffineTransform();

    // 2-color gradient context (JDK GradientPaintContext port), rebuilt
    // whenever the paint OR the device transform changes.
    private GradientPaintCtx gpCtx;
    private Object gpCtxPaint;
    private AffineTransform gpCtxXform;
    // Contexts of the LinearGradientPaint shim (HColorLinearGradient, SVG
    // sprites with gradients rendered in raster). VERBATIM routing of
    // LinearGradientPaint.createContext: 2 normalized stops + cycle != REPEAT
    // (upstream always uses the SRGB space) -> basic
    // java.awt.GradientPaintContext (lgFastCtx, same GradientPaintCtx port,
    // cyclic = cycle != NO_CYCLE); otherwise the multi-stop
    // LinearGradientPaintCtx port.
    private LinearGradientPaintCtx lgpCtx;
    private GradientPaintCtx lgFastCtx;
    private Object lgCtxPaint;
    private AffineTransform lgCtxXform;
    // Default foreground = WHITE, faithful to BufferedImage.createGraphics()
    // (SunGraphics2D(sd, Color.white, Color.black, font)). The cluster outline
    // shadow (drawOnlyLineShadowSpecial) draws WITHOUT setColor: a WHITE
    // silhouette (invisible once blurred on a white background) on the JDK;
    // the old BLACK default deposited a false gray shadow (residual +-1..3 on
    // shadowing-004/005/006). The circled-char hack (white ink without
    // setColor, see colorSet) becomes plain fidelity to the real default.
    private Color color = Color.WHITE;
    private Paint paint = Color.WHITE;
    // Circled-char compat (UnusedSpace): that path creates a black-background
    // TYPE_INT_RGB and drawStrings WITHOUT setColor, then reads
    // isPoint = (rgb & 0xFFFFFF)!=0. So it needs NON-black ink. The PNG path,
    // on the other hand, ALWAYS calls setColor before drawString. We switch
    // the default ink to white as long as no setColor/setPaint has happened.
    private boolean colorSet = false;
    private Stroke stroke = new BasicStroke(1f);
    private Font font;
    private Composite composite = AlphaComposite.SrcOver;
    // KEY_ANTIALIASING: default FALSE, faithful to SunGraphics2D
    // (antialiasHint OFF until a hint is set). The main canvas receives
    // ANTI_ALIASING_ON explicitly (EmptyImageBuilder right after
    // createGraphics), ditaa sets its own (BitmapRenderer), OFF is set e.g.
    // by ComponentRoseDelayLine (delay `...`). The old default of true
    // diverged on hint-less offscreens: DriverShadowedG2d (shadows) fills its
    // silhouette NON-AA on the JDK (binary pixel-center coverage) - our AA
    // edges changed the whole gradation after the blur.
    // true => Marlin AA path; false => the JDK's NON-AA path
    // (NearestPixelQuarter + binary coverage, quarter-pixel sample).
    // See docs/formats.md (PNG) and tests/verify_dash_noaa.java.
    private boolean antialias = false;

    // KEY_FRACTIONALMETRICS: by DEFAULT the JDK uses INTEGER metrics
    // (VALUE_FRACTIONALMETRICS_OFF) => the gray glyph is rendered HINTED (TT
    // bytecode interpreter, stem/baseline snap to the pixel grid).
    // DriverTextG2d flips it to ON (fractional, NO_HINTING) before each text.
    // The FIRST circled-char spot (DriverCenteredCharacterG2d, which sets NO
    // text hint) is therefore drawn FM=OFF = HINTED; subsequent spots inherit
    // the FM=ON left by the preceding text.
    private boolean fractionalMetrics = false;

    // Rectangular clip (device). null = no clip.
    private int clipX0, clipY0, clipX1, clipY1;
    // Complex SHAPE clip (drawOnlyLineShadowSpecial's Area: rect MINUS the
    // stroke, the shadow does not paint under the line): 0/255 device mask
    // rasterized by the non-AA port (NoAAFill), null for a rectangular clip.
    // clipShapeUser = the object that was set, returned by getClip() for the
    // driver's save/restore pair (identity transform on this path, dpi=1).
    private byte[] clipMask;
    private Shape clipShapeUser;
    private boolean hasClip = false;

    // 8-bit alpha coverage mask produced by the Marlin Renderer,
    // allocated on demand and reused (zero-filled over the bbox after each blit).
    private byte[] covMask;
    private final int[] covBbox = new int[4];

    public RasterGraphics2D(PortableImage target) {
        this.target = target;
        this.W = target.getWidth();
        this.H = target.getHeight();
    }

    // ====================== state ======================

    @Override public void setFont(Font font) { this.font = font; }
    @Override public Font getFont() { return font; }
    @Override public void setColor(Color c) { if (c != null) { this.color = c; this.paint = c; this.colorSet = true; } }
    @Override public Color getColor() { return color; }
    @Override public void setPaint(Paint p) {
        this.paint = p;
        if (p instanceof Color) this.color = (Color) p;
        this.colorSet = true;
    }
    @Override public Paint getPaint() { return paint; }
    @Override public void setStroke(Stroke s) { if (s != null) this.stroke = s; }
    @Override public Stroke getStroke() { return stroke; }
    @Override public void setComposite(Composite comp) {
        // The blend is HARD-WIRED SrcOver (blendPixel/blendCovMask, byte-exact
        // MaskBlit); no upstream driver sets any other rule (verified on jar
        // 1.2026.6: zero setComposite calls on the g2d path). Any non-SrcOver
        // rule would silently be rendered as SrcOver -> LOUD refusal rather
        // than wrong bytes (loud-failure discipline).
        if (comp == null) return;
        if (comp instanceof AlphaComposite
                && ((AlphaComposite) comp).getRule() != AlphaComposite.SRC_OVER)
            throw new UnsupportedOperationException(
                    "RasterGraphics2D: AlphaComposite rule " + ((AlphaComposite) comp).getRule()
                    + " not wired (SrcOver blend only)");
        this.composite = comp;
    }
    @Override public Composite getComposite() { return composite; }

    @Override public AffineTransform getTransform() { return new AffineTransform(transform); }
    @Override public void setTransform(AffineTransform tx) {
        this.transform = (tx == null) ? new AffineTransform() : new AffineTransform(tx);
    }
    @Override public void transform(AffineTransform tx) { if (tx != null) transform.concatenate(tx); }
    @Override public void translate(int x, int y) { transform.translate(x, y); }
    @Override public void translate(double tx, double ty) { transform.translate(tx, ty); }
    @Override public void rotate(double theta) { transform.rotate(theta); }
    @Override public void rotate(double theta, double x, double y) { transform.rotate(theta, x, y); }
    @Override public void scale(double sx, double sy) { transform.scale(sx, sy); }
    @Override public void shear(double shx, double shy) { transform.shear(shx, shy); }

    // ====================== clip ======================

    @Override public void setClip(Shape c) {
        if (c == null) { hasClip = false; clipMask = null; clipShapeUser = null; return; }
        clipShapeUser = c;
        // COMPLEX Shape (Area, Path...): rect bounds below + device mask =
        // the JDK's Region (VERBATIM ShapeSpanIterator port, adjust=ON, see
        // NoAAFill.clipRegionMask, fuzz 0 diff / 36 M px vs JVM setClip).
        if (!(c instanceof java.awt.geom.Rectangle2D) && !(c instanceof Rectangle)) {
            clipMask = NoAAFill.clipRegionMask(c, transform, W, H);
        } else {
            clipMask = null;
        }
        // The clip is set in USER coordinates (UGraphicG2d.setClip sets a
        // user-space Rectangle2D.Double); SunGraphics2D transforms it by the
        // device transform. We reproduce that: transform the rect by
        // `transform` then take its integer device bounds. (Crucial for teoz,
        // which sets interception clips; without the transform the content was
        // clipped to white.)
        // Clip edge rounding = sun.java2d.pipe.Region.clipRound VERBATIM
        // (jdk25u): ceil(v - 0.5) on EACH edge (inclusive start, EXCLUSIVE
        // end). A fractional rect [24.5244, 133.248] yields pixels [25, 133) -
        // a pixel is included iff its CENTER is inside the rect. The old
        // Rectangle.getBounds() (integer bounding box, [24, 134)) kept 1 px
        // too many on each side -> the AA ink of a clipped stroke bled one
        // pixel vs the CLI (the `newpage` separator of png-023/024, proven by
        // tests/verify_newpage.java). NB: the floor(v + 0.5) approximation
        // used until 2026-08 diverges from ceil(v - 0.5) at EXACT
        // HALF-INTEGERS (4.5 -> 5 vs 4, latent tracker A2.19) - verbatim port.
        // CRUCIAL: the teoz clip (PlayingSpaceWithParticipants.drawU) is set
        // with a Double.MAX_VALUE ("infinite") width/height UClip -> double
        // arithmetic clamped to the image BEFORE the int cast (otherwise
        // overflow -> culling, the 2nd parallel `&` message vanished from the
        // PNG).
        java.awt.geom.Rectangle2D b = transform.createTransformedShape(c).getBounds2D();
        clipX0 = Math.max(0, clipRound(b.getMinX()));
        clipY0 = Math.max(0, clipRound(b.getMinY()));
        clipX1 = Math.min(W, clipRound(Math.min((double) W, b.getMaxX())));
        clipY1 = Math.min(H, clipRound(Math.min((double) H, b.getMaxY())));
        hasClip = true;
    }

    // VERBATIM sun.java2d.pipe.Region.clipRound (openjdk/jdk25u@jdk-25.0.5-ga).
    public static int clipRound(final double coordinate) {
        final double newv = coordinate - 0.5;
        if (newv < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        if (newv > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) Math.ceil(newv);
    }
    @Override public void setClip(int x, int y, int width, int height) {
        clipX0 = x; clipY0 = y;
        clipX1 = (int) Math.min((long) W, (long) x + width);
        clipY1 = (int) Math.min((long) H, (long) y + height);
        hasClip = true;
        clipMask = null;
        clipShapeUser = null;
    }
    @Override public void clipRect(int x, int y, int width, int height) {
        if (!hasClip) { setClip(x, y, width, height); return; }
        clipX0 = Math.max(clipX0, x); clipY0 = Math.max(clipY0, y);
        clipX1 = (int) Math.min((long) clipX1, (long) x + width);
        clipY1 = (int) Math.min((long) clipY1, (long) y + height);
    }
    @Override public void clip(Shape s) {
        if (s == null) return;
        // Same Region.clipRound rounding as setClip on ALL four edges
        // (intersection with the existing clip). x1/y1 used to go through
        // floor(v + 0.5), which is 1px larger than the JDK at exact
        // half-integers on the max edges (clipRound = ceil(v - 0.5)).
        java.awt.geom.Rectangle2D b = transform.createTransformedShape(s).getBounds2D();
        int x0 = clipRound(b.getMinX()), y0 = clipRound(b.getMinY());
        int x1 = Math.min(W, clipRound(Math.min((double) W, b.getMaxX())));
        int y1 = Math.min(H, clipRound(Math.min((double) H, b.getMaxY())));
        if (!hasClip) { clipX0 = x0; clipY0 = y0; clipX1 = x1; clipY1 = y1; hasClip = true; return; }
        clipX0 = Math.max(clipX0, x0); clipY0 = Math.max(clipY0, y0);
        clipX1 = Math.min(clipX1, x1); clipY1 = Math.min(clipY1, y1);
    }
    @Override public Shape getClip() {
        if (!hasClip) return null;
        // Complex shape: return the object that was set (shadow driver's
        // save/restore); rect: historical behavior (device Rectangle).
        if (clipShapeUser != null && clipMask != null) return clipShapeUser;
        return new Rectangle(clipX0, clipY0, clipX1 - clipX0, clipY1 - clipY0);
    }
    @Override public Rectangle getClipBounds() { return hasClip ? new Rectangle(clipX0, clipY0, clipX1 - clipX0, clipY1 - clipY0) : new Rectangle(0, 0, W, H); }

    // ====================== fill / draw ======================

    // GATE: the heavy rasterizer entry points (fill/draw/drawLine/fillRect/
    // gray glyphs) are only pulled if feature.format.png. BuildConfig.FORMAT_PNG
    // is a static final -> when false, those bodies become dead code and TeaVM
    // tree-shakes fillPath/rasterizeAA/blitGlyphGray + the whole Marlin port
    // (MarlinStroke/Stroker/Dasher). The circled-char path (MONO drawString,
    // !colorSet) stays in every build.
    @Override public void fill(Shape s) {
        if (!BuildConfig.FORMAT_PNG || s == null) return;
        // AA OFF (DriverShadowedG2d shadow offscreen, no hint set =>
        // SunGraphics2D default): two distinct JDK paths, measured then
        // ported (see NoAAFill):
        //  - fill(Rectangle2D) => PixelToParallelogramConverter normalization,
        //    bounds [floor(v0+0.25), floor(v1+0.25)) per axis;
        //  - other shapes => LoopPipe.fill -> native FillPath = VERBATIM
        //    ProcessPath.c port (NoAAFill, fuzz 0 diff / 441 M px vs JVM).
        if (!antialias) {
            if (s instanceof java.awt.geom.Rectangle2D) {
                final java.awt.geom.Rectangle2D r = (java.awt.geom.Rectangle2D) s;
                fillRectNoAA(r.getX(), r.getY(), r.getWidth(), r.getHeight());
            } else {
                rasterizeFillNoAA(s);
            }
            return;
        }
        // JDK FAST-PATH: g.fill(Rectangle2D) (AA ON) takes
        // PixelToParallelogramConverter.fill -> fillRectangle ->
        // MaskFill.FillAAPgram (ANALYTIC area coverage, NOT Marlin).
        // DriverRectangleG2d fills a Rectangle2D$Double for the boxes => this
        // path is dominant.
        if (s instanceof java.awt.geom.Rectangle2D) {
            final java.awt.geom.Rectangle2D r = (java.awt.geom.Rectangle2D) s;
            if (r.getWidth() > 0 && r.getHeight() > 0) {
                fillRectFastPath(r.getX(), r.getY(), r.getWidth(), r.getHeight());
                return;
            }
        }
        // FILL: Marlin ANALYTIC alpha coverage. The PathIterator
        // is taken in DEVICE coordinates (transform applied) WITHOUT
        // flattening (Marlin handles quad/cubic). The fill path is NOT
        // normalized (NormMode.OFF on the Marlin side: only strokes are
        // normalized).
        rasterizeMarlin(s.getPathIterator(transform), windingRuleOf(s), false);
    }

    @Override public void draw(Shape s) {
        if (!BuildConfig.FORMAT_PNG || s == null) return;
        // AA OFF + THIN SOLID stroke (STROKE_THIN, the default stroke of a
        // fresh g2d: DriverShadowedG2d drawOnlyLineShadow/isLine shadows):
        // VERBATIM port of the JDK path (doDrawPath ProcessPath.c; Line2D
        // routed to Bresenham drawGeneralLine like the converter, see
        // NoAAFill.drawThin, fuzz 0 diff / 153 M px). DASHED strokes (delay
        // `...`) and Rectangle2D keep their existing paths (calibrated,
        // outside drawThin's scope as on the JDK).
        if (!antialias && stroke instanceof BasicStroke) {
            final BasicStroke bs0 = (BasicStroke) stroke;
            if (bs0.getLineWidth() <= 1.5f && bs0.getDashArray() == null
                    && !(s instanceof java.awt.geom.Rectangle2D)) {
                drawThinNoAA(s);
                return;
            }
        }
        // JDK FAST-PATH: g.draw(Rectangle2D) with a dash-less JOIN_MITER
        // BasicStroke (the DriverRectangleG2d.drawBorder case =
        // new BasicStroke(thickness)) takes
        // PixelToParallelogramConverter.draw -> drawRectangle ->
        // MaskFill.DrawAAPgram (analytic ring, NOT Marlin).
        if (antialias && stroke instanceof BasicStroke) {
            final BasicStroke bs = (BasicStroke) stroke;
            if (s instanceof java.awt.geom.Rectangle2D
                    && bs.getLineJoin() == BasicStroke.JOIN_MITER && bs.getDashArray() == null) {
                final java.awt.geom.Rectangle2D r = (java.awt.geom.Rectangle2D) s;
                if (r.getWidth() >= 0 && r.getHeight() >= 0) {
                    drawRectFastPath(r.getX(), r.getY(), r.getWidth(), r.getHeight(),
                                     bs.getLineWidth());
                    return;
                }
            } else if (s instanceof java.awt.geom.Line2D) {
                // JDK FAST-PATH: g.draw(Line2D) takes
                // PixelToParallelogramConverter.drawGeneralLine ->
                // fillParallelogram (= MaskFill.FillAAPgram, the SAME analytic
                // path as rectangles), NOT the Marlin stroker.
                final java.awt.geom.Line2D l = (java.awt.geom.Line2D) s;
                if (drawGeneralLineFastPath(l.getX1(), l.getY1(), l.getX2(), l.getY2(), bs)) {
                    return;
                }
            }
        }
        strokeMarlin(s);
    }

    private static int windingRuleOf(Shape s) {
        // PlantUML: fills go through GeneralPath/Area (WIND_EVEN_ODD or
        // NON_ZERO depending on the path); we read the PathIterator's rule.
        return s.getPathIterator(null).getWindingRule();
    }

    /**
     * Widens `s` through the Marlin port (Stroker + Dasher byte-faithful to
     * the JDK): grabs width/cap/join/miterlimit/dash/dashPhase from the
     * current BasicStroke, produces the FILLED OUTLINE in device coordinates,
     * then rasterizes it through the existing AA fill. Sequence lifelines
     * (BasicStroke dash {5,5}) are thus rendered DASHED, and the stroke
     * geometry (width, joins, caps, pixel-quarter normalization) matches the
     * CLI.
     */
    private void strokeMarlin(Shape s) {
        float lw = 1f, miter = 10f, dashPhase = 0f;
        int cap = BasicStroke.CAP_SQUARE, join = BasicStroke.JOIN_MITER;
        float[] dash = null;
        if (stroke instanceof BasicStroke) {
            BasicStroke bs = (BasicStroke) stroke;
            lw = bs.getLineWidth();
            cap = bs.getEndCap();
            join = bs.getLineJoin();
            miter = bs.getMiterLimit();
            dash = bs.getDashArray();
            dashPhase = bs.getDashPhase();
        }
        if (lw <= 0f) lw = 1f;
        // Filled outline in device space (transform = PNG scale applied by
        // Marlin). With AA OFF (e.g. delay `...` via ComponentRoseDelayLine)
        // the JDK normalizes to NearestPixelQuarter (floor(c+0.25)+0.25) at
        // the stroker's entry, THEN fills the outline NON-AA (binary
        // coverage, quarter-pixel sample (px+0.25, py+0.25)). With AA ON:
        // NearestPixelCenter + Marlin AA Renderer.
        final boolean noAA = !antialias;
        Shape contour = org.plantumlwasm.shim.sun_java2d.marlin.MarlinStroke
                .stroke(s, transform, lw, cap, join, miter, dash, dashPhase, noAA);
        if (noAA) {
            rasterizeStrokeNoAA(contour);
            return;
        }
        // The stroke outline is ALREADY in device space AND already
        // normalized (the NearestPixelCenter normalization is applied by
        // MarlinStroke at the stroker's ENTRY): we feed it TO the Renderer
        // WITHOUT re-normalizing (normalize=false), exactly as the JDK sends
        // the stroker's output to the Renderer (WIND_NON_ZERO).
        rasterizeMarlin(contour.getPathIterator(null),
                java.awt.geom.PathIterator.WIND_NON_ZERO, false);
    }

    /**
     * Rasterizes `pi` (DEVICE coordinates) into analytic alpha coverage via
     * the ported Marlin Renderer, then blits the coverage into
     * the target through the byte-exact MaskFill
     * (blend = (src*a + dst*(255-a) + 127)/255). The 8-bit alpha mask is
     * produced by MarlinRasterizer; only the touched rectangle (bbox) is
     * blitted then re-cleared for reuse.
     */
    private void rasterizeMarlin(java.awt.geom.PathIterator pi, int windingRule,
                                 boolean normalize) {
        if (covMask == null) {
            covMask = new byte[W * H];
        }
        final boolean rendered = org.plantumlwasm.shim.sun_java2d.marlin.MarlinRasterizer
                .rasterize(pi, windingRule, covMask, W, H, normalize, covBbox);
        if (!rendered) return;
        blendCovMask(covBbox[0], covBbox[1], covBbox[2], covBbox[3]);
    }

    /**
     * Rasterizes the FILLED OUTLINE of a NON-ANTIALIASED stroke
     * (KEY_ANTIALIASING = VALUE_ANTIALIAS_OFF). Reproduces the JDK's non-AA
     * path: the outline produced by the stroker (already
     * NearestPixelQuarter-normalized upstream) is filled with BINARY coverage
     * (0 or 255), a pixel (px,py) being covered iff its QUARTER-PIXEL sample
     * (px+0.25, py+0.25) is inside the outline under the non-zero rule.
     * Verified byte-exact vs g.draw(AA OFF) on the delay `...` geometries
     * (tests/verify_dash_noaa.java). Coverage 255 = full ink.
     */
    private void rasterizeStrokeNoAA(Shape contour) {
        if (covMask == null) covMask = new byte[W * H];
        // 1) flatten the outline into line segments (straight-line dashes
        //    yield rectangles; fine flatness for curved caps/joins).
        final java.awt.geom.PathIterator pi = contour.getPathIterator(null, 0.1d);
        // edges stored as (x0,y0,x1,y1); device bbox.
        double[] ex0 = new double[64], ey0 = new double[64], ex1 = new double[64], ey1 = new double[64];
        int nE = 0;
        final double[] c = new double[6];
        double sx = 0, sy = 0, px = 0, py = 0;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (; !pi.isDone(); pi.next()) {
            final int t = pi.currentSegment(c);
            double nx, ny;
            switch (t) {
                case java.awt.geom.PathIterator.SEG_MOVETO: sx = px = c[0]; sy = py = c[1]; continue;
                case java.awt.geom.PathIterator.SEG_LINETO: nx = c[0]; ny = c[1]; break;
                case java.awt.geom.PathIterator.SEG_CLOSE:  nx = sx; ny = sy; break;
                default: continue; // no quad/cubic after flatten
            }
            if (nE == ex0.length) {
                int ncap = nE * 2;
                ex0 = java.util.Arrays.copyOf(ex0, ncap); ey0 = java.util.Arrays.copyOf(ey0, ncap);
                ex1 = java.util.Arrays.copyOf(ex1, ncap); ey1 = java.util.Arrays.copyOf(ey1, ncap);
            }
            ex0[nE] = px; ey0[nE] = py; ex1[nE] = nx; ey1[nE] = ny; nE++;
            if (px < minX) minX = px; if (nx < minX) minX = nx;
            if (px > maxX) maxX = px; if (nx > maxX) maxX = nx;
            if (py < minY) minY = py; if (ny < minY) minY = ny;
            if (py > maxY) maxY = py; if (ny > maxY) maxY = ny;
            px = nx; py = ny;
        }
        if (nE == 0) return;
        int bx0 = (int) Math.floor(minX) - 1, bx1 = (int) Math.ceil(maxX) + 1;
        int by0 = (int) Math.floor(minY) - 1, by1 = (int) Math.ceil(maxY) + 1;
        if (bx0 < 0) bx0 = 0; if (by0 < 0) by0 = 0;
        if (bx1 > W) bx1 = W; if (by1 > H) by1 = H;
        if (bx1 <= bx0 || by1 <= by0) return;
        // 2) binary coverage: quarter-pixel sample + non-zero winding.
        boolean any = false;
        for (int y = by0; y < by1; y++) {
            final double sampY = y + 0.25d;
            for (int x = bx0; x < bx1; x++) {
                final double sampX = x + 0.25d;
                int wind = 0;
                for (int i = 0; i < nE; i++) {
                    final double y0 = ey0[i], y1 = ey1[i];
                    if (y0 == y1) continue;
                    // ray toward +x: crossing if sampY in [min(y0,y1), max(y0,y1))
                    if ((y0 <= sampY) == (y1 <= sampY)) continue;
                    final double xx = ex0[i] + (sampY - y0) / (y1 - y0) * (ex1[i] - ex0[i]);
                    if (xx > sampX) wind += (y1 > y0) ? 1 : -1;
                }
                if (wind != 0) { covMask[y * W + x] = (byte) 0xFF; any = true; }
            }
        }
        if (!any) return;
        blendCovMask(bx0, by0, bx1, by1);
    }

    /**
     * NON-ANTIALIASED fill of a NON-rectangle shape (KEY_ANTIALIASING = OFF,
     * SunGraphics2D default, the DriverShadowedG2d shadow offscreen path):
     * delegated to the VERBATIM ProcessPath.c port (NoAAFill, chain
     * LoopPipe.fill -> FillPath, fuzz 0 diff / 441 M px vs JVM). The
     * INCLUSIVE spans [x0, x1] set binary 255 coverage in covMask, then the
     * standard blit applies (ink/clip identical to the AA paths).
     */
    private void rasterizeFillNoAA(Shape s) {
        if (covMask == null) covMask = new byte[W * H];
        final int[] bbox = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        NoAAFill.fill(s, transform, W, H, (x0, x1, y) -> {
            final int base = y * W;
            for (int x = x0; x <= x1; x++) covMask[base + x] = (byte) 0xFF;
            if (x0 < bbox[0]) bbox[0] = x0;
            if (y < bbox[1]) bbox[1] = y;
            if (x1 + 1 > bbox[2]) bbox[2] = x1 + 1;
            if (y + 1 > bbox[3]) bbox[3] = y + 1;
        });
        if (bbox[2] <= bbox[0]) return;
        blendCovMask(bbox[0], bbox[1], bbox[2], bbox[3]);
    }

    /** Non-AA THIN SOLID stroke: pixels from the NoAAFill.drawThin port set
     *  as binary coverage then blitted (standard ink/clip). */
    private void drawThinNoAA(Shape s) {
        if (covMask == null) covMask = new byte[W * H];
        final int[] bbox = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        NoAAFill.drawThin(s, transform, W, H, (x, y) -> {
            covMask[y * W + x] = (byte) 0xFF;
            if (x < bbox[0]) bbox[0] = x;
            if (y < bbox[1]) bbox[1] = y;
            if (x + 1 > bbox[2]) bbox[2] = x + 1;
            if (y + 1 > bbox[3]) bbox[3] = y + 1;
        });
        if (bbox[2] <= bbox[0]) return;
        blendCovMask(bbox[0], bbox[1], bbox[2], bbox[3]);
    }

    /**
     * NON-ANTIALIASED fill(Rectangle2D): the JDK goes through the
     * PixelToParallelogramConverter normalization, device bounds
     * [floor(v0 + 0.25), floor(v1 + 0.25)) on each axis (MEASURED rule, 5/5
     * discriminating cases vs floor(v+0.125), see NoAAFill). Transform
     * applied like the converter (user corners -> device by the current
     * transform, axis by axis: our transforms carry no rotation on this
     * path, like the converter which only accepts translate/scale).
     */
    private void fillRectNoAA(double rx, double ry, double rw, double rh) {
        if (covMask == null) covMask = new byte[W * H];
        final double dx1 = transform.getScaleX(), dy2 = transform.getScaleY();
        final double px = rx * dx1 + transform.getTranslateX();
        final double py = ry * dy2 + transform.getTranslateY();
        final double qx = (rx + rw) * dx1 + transform.getTranslateX();
        final double qy = (ry + rh) * dy2 + transform.getTranslateY();
        int x0 = (int) Math.floor(Math.min(px, qx) + 0.25);
        int y0 = (int) Math.floor(Math.min(py, qy) + 0.25);
        int x1 = (int) Math.floor(Math.max(px, qx) + 0.25);
        int y1 = (int) Math.floor(Math.max(py, qy) + 0.25);
        if (x0 < 0) x0 = 0; if (y0 < 0) y0 = 0;
        if (x1 > W) x1 = W; if (y1 > H) y1 = H;
        if (x1 <= x0 || y1 <= y0) return;
        for (int y = y0; y < y1; y++) {
            final int base = y * W;
            for (int x = x0; x < x1; x++) covMask[base + x] = (byte) 0xFF;
        }
        blendCovMask(x0, y0, x1, y1);
    }

    /**
     * Blits the coverage stored in {@code covMask} (over the bbox [bx0,by0,
     * bx1,by1), x1/y1 exclusive) through the byte-exact MaskFill, then
     * re-clears that bbox for the next primitive. Ink = current paint (Color
     * or GradientPaint), rectangular clip applied at the blit. Shared by the
     * Marlin Renderer and the parallelogram fast-path (PgramAA).
     */
    private void blendCovMask(int bx0, int by0, int bx1, int by1) {
        // clamp to the image
        if (bx0 < 0) bx0 = 0; if (by0 < 0) by0 = 0;
        if (bx1 > W) bx1 = W; if (by1 > H) by1 = H;
        if (bx1 <= bx0 || by1 <= by0) return;
        // rectangular clip (applied at the blit, as the 4x4 used to do)
        int cx0 = bx0, cy0 = by0, cx1 = bx1, cy1 = by1;
        if (hasClip) {
            cx0 = Math.max(cx0, clipX0); cy0 = Math.max(cy0, clipY0);
            cx1 = Math.min(cx1, clipX1); cy1 = Math.min(cy1, clipY1);
        }

        final boolean gradient = paint instanceof GradientPaint
                || paint instanceof java.awt.LinearGradientPaint;
        final int rgba = paintRgbaAt(0, 0);   // also resolves the lg* contexts
        final int srcA = (rgba >>> 24) & 0xff;
        // Effective 2-color context: direct GradientPaint or the
        // LinearGradientPaint shim's fast-path (createContext routing, see
        // resolveLinearGradient).
        final GradientPaintCtx gctx = paint instanceof GradientPaint ? gpCtx
                : paint instanceof java.awt.LinearGradientPaint ? lgFastCtx
                : null;
        final LinearGradientPaintCtx lctx =
                paint instanceof java.awt.LinearGradientPaint ? lgpCtx : null;

        if (lctx != null) {
            // Multi-stop: VERBATIM cadence of LinearGradientPaintContext
            // .fillRaster per 32x32 tile (AAShapePipe.renderTiles): g
            // recomputed PER ROW (initConst + dgdY*(y+i)), accumulated
            // += dgdX per pixel. The alpha comes from the gradient PIXEL
            // (SVG stop-opacity), modulated by the coverage like MaskBlit
            // IntArgb.
            final int TILE = 32;
            final float dgdX = lctx.dgdX();
            for (int ty = cy0; ty < cy1; ty += TILE) {
                final int yend = Math.min(ty + TILE, cy1);
                for (int tx = cx0; tx < cx1; tx += TILE) {
                    final int xend = Math.min(tx + TILE, cx1);
                    for (int y = ty; y < yend; y++) {
                        float g = lctx.gAt(tx, y);
                        final int rowBase = y * W;
                        for (int x = tx; x < xend; x++) {
                            final int cov = covMask[rowBase + x] & 0xff;
                            if (cov != 0) {
                                final int pix = lctx.indexIntoGradientsArrays(g);
                                final int pa = pix >>> 24;
                                final int a = (pa == 255) ? cov : (pa * cov + 127) / 255;
                                if (a != 0) {
                                    blendPixel(x, y, pix, a);
                                }
                            }
                            g += dgdX;
                        }
                    }
                }
            }
        } else if (gradient && gctx != null && !gctx.isCyclic()) {
            // Reproduces sun.java2d.pipe.AAShapePipe.renderTiles: the gradient
            // is sampled in 32x32 TILES from the device bbox origin
            // (cx0,cy0 = abox), each tile calling
            // GradientPaintContext.getRaster => rowrel DIRECT at the tile
            // origin then incremental accumulation (colrel += dx per pixel,
            // rowrel += dy per row). Reproducing THIS cadence is mandatory
            // for byte parity: the direct per-pixel computation drifts by a
            // few ULP and flips the (int)(colrel*256) index.
            final int TILE = 32;
            final double gdx = gctx.dx(), gdy = gctx.dy();
            for (int ty = cy0; ty < cy1; ty += TILE) {
                final int yend = Math.min(ty + TILE, cy1);
                for (int tx = cx0; tx < cx1; tx += TILE) {
                    final int xend = Math.min(tx + TILE, cx1);
                    double rowrel = gctx.rowrelAt(tx, ty);
                    for (int y = ty; y < yend; y++) {
                        double colrel = rowrel;
                        final int rowBase = y * W;
                        for (int x = tx; x < xend; x++) {
                            final int cov = covMask[rowBase + x] & 0xff;
                            if (cov != 0) {
                                final int a = (srcA == 255) ? cov : (srcA * cov + 127) / 255;
                                if (a != 0) {
                                    blendPixel(x, y, gctx.colorForColrel(colrel), a);
                                }
                            }
                            colrel += gdx;
                        }
                        rowrel += gdy;
                    }
                }
            }
        } else {
            for (int y = cy0; y < cy1; y++) {
                final int rowBase = y * W;
                for (int x = cx0; x < cx1; x++) {
                    final int cov = covMask[rowBase + x] & 0xff; // 0..255
                    if (cov == 0) continue;
                    // effective alpha = coverage x ink alpha (MaskFill: the
                    // coverage is modulated by the source alpha).
                    final int a = (srcA == 255) ? cov : (srcA * cov + 127) / 255;
                    if (a != 0) {
                        final int pix = gradient ? paintRgbaAt(x, y) : rgba;
                        blendPixel(x, y, pix, a);
                    }
                }
            }
        }
        // Re-clears ONLY the actually written bbox (>= the blitted area) for
        // the next primitive (the mask is shared/reused).
        for (int y = by0; y < by1; y++) {
            java.util.Arrays.fill(covMask, y * W + bx0, y * W + bx1, (byte) 0);
        }
    }

    // ====================== Rectangle2D fast-path (PgramAA) ======================

    /**
     * Reproduces PixelToParallelogramConverter.fillRectangle (adjustfill=false
     * for AA => NO normalization): transforms the rect (rx,ry,rw,rh) through
     * the {@code transform} matrix into a parallelogram
     * (px,py,dx1,dy1,dx2,dy2), then PgramAA.fillPgram (= native
     * MaskFill.FillAAPgram). Device coords => rendering byte-identical to the
     * JDK's g.fill(Rectangle2D) (proven outside WASM).
     */
    private void fillRectFastPath(double rx, double ry, double rw, double rh) {
        if (covMask == null) covMask = new byte[W * H];
        double dx1 = transform.getScaleX(), dy1 = transform.getShearY();
        double dx2 = transform.getShearX(), dy2 = transform.getScaleY();
        double px = rx * dx1 + ry * dx2 + transform.getTranslateX();
        double py = rx * dy1 + ry * dy2 + transform.getTranslateY();
        dx1 *= rw; dy1 *= rw; dx2 *= rh; dy2 *= rh;
        // adjustfill=false (AA) => no fill normalization.
        // Like drawRectFastPath: PgramAA (byte-exact fillParallelogram) ONLY
        // for a solid color; a non-solid paint (gradient) is routed by the
        // JDK to outrenderer.fillParallelogram => general Renderer (analytic
        // per-cell coverage, differs from AAPgram by ~1/255). We reproduce
        // that routing.
        if (!(paint instanceof Color)) {
            rasterizePgram(px, py, dx1, dy1, dx2, dy2);
            return;
        }
        if (org.plantumlwasm.shim.sun_java2d.marlin.PgramAA
                .fillPgram(px, py, dx1, dy1, dx2, dy2, covMask, W, H, covBbox)) {
            blendCovMask(covBbox[0], covBbox[1], covBbox[2], covBbox[3]);
        }
    }

    /**
     * Reproduces PixelToParallelogramConverter.drawRectangle
     * (STROKE_NORMALIZE, the SunGraphics2D default - PlantUML does not set
     * STROKE_PURE): transforms the rect into a parallelogram, NORMALIZES the
     * corners (floor(v+0.001)+0.499), computes lw1/lw2 = len(transformed)*lw,
     * and calls fillOuterParallelogram (if the stroke consumes the hole) or
     * PgramAA.drawPgram (= native MaskFill.DrawAAPgram). Device coords =>
     * byte-identical to the JDK's g.draw(Rectangle2D) (proven outside WASM).
     */
    private void drawRectFastPath(double rx, double ry, double rw, double rh, double lw) {
        if (covMask == null) covMask = new byte[W * H];
        final double minPenSize = 1.0 / 8.0, normPosition = 0.499, normRoundingBias = 0.001;
        double dx1 = transform.getScaleX(), dy1 = transform.getShearY();
        double dx2 = transform.getShearX(), dy2 = transform.getScaleY();
        double px = rx * dx1 + ry * dx2 + transform.getTranslateX();
        double py = rx * dy1 + ry * dy2 + transform.getTranslateY();
        double lw1 = pgLen(dx1, dy1) * lw, lw2 = pgLen(dx2, dy2) * lw;
        dx1 *= rw; dy1 *= rw; dx2 *= rh; dy2 *= rh;
        // STROKE_NORMALIZE (strokeHint != PURE)
        double newx = Math.floor(px + normRoundingBias) + normPosition;
        double newy = Math.floor(py + normRoundingBias) + normPosition;
        dx1 = (Math.floor(px + dx1 + normRoundingBias) + normPosition) - newx;
        dy1 = (Math.floor(py + dy1 + normRoundingBias) + normPosition) - newy;
        dx2 = (Math.floor(px + dx2 + normRoundingBias) + normPosition) - newx;
        dy2 = (Math.floor(py + dy2 + normRoundingBias) + normPosition) - newy;
        px = newx; py = newy;
        lw1 = Math.max(lw1, minPenSize); lw2 = Math.max(lw2, minPenSize);
        double len1 = pgLen(dx1, dy1), len2 = pgLen(dx2, dy2);
        // PixelToParallelogramConverter only uses the AAPgram blit (PgramAA)
        // for a SOLID COLOR; for a non-solid paint (gradient/texture) it
        // routes through outrenderer.{fill,draw}Parallelogram => general
        // Renderer (analytic per-cell coverage), which differs from the
        // AAPgram by ~1/255 on a rectangle outline (e.g. class-055/068:
        // gradient border). We reproduce that routing: solid => PgramAA
        // (byte-exact); non-solid => pgram/ring rasterized by Marlin (like
        // the JDK Renderer).
        final boolean solid = paint instanceof Color;
        boolean rendered;
        if (lw1 >= len1 || lw2 >= len2) {
            // fillOuterParallelogram: the stroke fills the whole hole => full pgram.
            double udx1 = dx1 / len1, udy1 = dy1 / len1, udx2 = dx2 / len2, udy2 = dy2 / len2;
            if (len1 == 0) {
                if (len2 == 0) { udx2 = 0; udy2 = 1; }
                udx1 = udy2; udy1 = -udx2;
            } else if (len2 == 0) { udx2 = udy1; udy2 = -udx1; }
            udx1 *= lw1; udy1 *= lw1; udx2 *= lw2; udy2 *= lw2;
            px -= (udx1 + udx2) / 2; py -= (udy1 + udy2) / 2;
            dx1 += udx1; dy1 += udy1; dx2 += udx2; dy2 += udy2;
            if (!solid) { rasterizePgram(px, py, dx1, dy1, dx2, dy2); return; }
            rendered = org.plantumlwasm.shim.sun_java2d.marlin.PgramAA
                    .fillPgram(px, py, dx1, dy1, dx2, dy2, covMask, W, H, covBbox);
        } else {
            if (!solid) {
                rasterizePgramRing(px, py, dx1, dy1, dx2, dy2, lw1, len1, lw2, len2);
                return;
            }
            rendered = org.plantumlwasm.shim.sun_java2d.marlin.PgramAA
                    .drawPgram(px, py, dx1, dy1, dx2, dy2, lw1 / len1, lw2 / len2,
                               covMask, W, H, covBbox);
        }
        if (rendered) blendCovMask(covBbox[0], covBbox[1], covBbox[2], covBbox[3]);
    }

    /** Fills a parallelogram (px,py + edges d1,d2) through the Marlin
     *  Renderer (like outrenderer.fillParallelogram for a non-solid paint). */
    private void rasterizePgram(double px, double py, double dx1, double dy1, double dx2, double dy2) {
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        p.moveTo(px, py);
        p.lineTo(px + dx1, py + dy1);
        p.lineTo(px + dx1 + dx2, py + dy1 + dy2);
        p.lineTo(px + dx2, py + dy2);
        p.closePath();
        rasterizeMarlin(p.getPathIterator(null), java.awt.geom.PathIterator.WIND_NON_ZERO, false);
    }

    /** Outline (ring) of a stroked rectangle-parallelogram: outer pgram minus
     *  inner (the pen straddles the edge), rasterized by the Marlin Renderer
     *  (like outrenderer.drawParallelogram for a non-solid paint). The
     *  half-pens are carried along the edges (u = edge*pen/length), exactly
     *  like the JDK's fillOuterParallelogram. */
    private void rasterizePgramRing(double px, double py, double dx1, double dy1, double dx2, double dy2,
                                    double lw1, double len1, double lw2, double len2) {
        double u1x = dx1 * lw1 / len1, u1y = dy1 * lw1 / len1;
        double u2x = dx2 * lw2 / len2, u2y = dy2 * lw2 / len2;
        double ox = px - (u1x + u2x) / 2, oy = py - (u1y + u2y) / 2;
        double od1x = dx1 + u1x, od1y = dy1 + u1y, od2x = dx2 + u2x, od2y = dy2 + u2y;
        double ix = px + (u1x + u2x) / 2, iy = py + (u1y + u2y) / 2;
        double id1x = dx1 - u1x, id1y = dy1 - u1y, id2x = dx2 - u2x, id2y = dy2 - u2y;
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        // outer pgram
        p.moveTo(ox, oy);
        p.lineTo(ox + od1x, oy + od1y);
        p.lineTo(ox + od1x + od2x, oy + od1y + od2y);
        p.lineTo(ox + od2x, oy + od2y);
        p.closePath();
        // inner pgram = hole (REVERSED winding, non-zero rule)
        p.moveTo(ix, iy);
        p.lineTo(ix + id2x, iy + id2y);
        p.lineTo(ix + id1x + id2x, iy + id1y + id2y);
        p.lineTo(ix + id1x, iy + id1y);
        p.closePath();
        rasterizeMarlin(p.getPathIterator(null), java.awt.geom.PathIterator.WIND_NON_ZERO, false);
    }

    /**
     * Reproduces PixelToParallelogramConverter.drawGeneralLine (OpenJDK 25,
     * sun.java2d.pipe): it is the path g.draw(Line2D)/g.drawLine take when AA
     * is ON and the stroke is a dash-less BasicStroke with cap != ROUND. The
     * JDK does NOT go through the Marlin stroker: it builds a parallelogram
     * (the stroke's oriented rectangle) and fills it via fillParallelogram
     * (= native MaskFill.FillAAPgram = our PgramAA.fillPgram, proven
     * byte-exact on an oblique stroke, see tests/verify_pgram_line.java).
     *
     * Returns false if the fast-path conditions are not met (dash,
     * CAP_ROUND) => the caller falls back to strokeMarlin.
     */
    private boolean drawGeneralLineFastPath(double ux1, double uy1, double ux2, double uy2,
                                            BasicStroke bs) {
        final int cap = bs.getEndCap();
        if (cap == BasicStroke.CAP_ROUND || bs.getDashArray() != null) return false;
        if (covMask == null) covMask = new byte[W * H];
        final double minPenSize = 1.0 / 8.0, normPosition = 0.499, normRoundingBias = 0.001;
        double lw = bs.getLineWidth();
        // user-space delta (used to compute the transformed perpendicular width)
        double dx = ux2 - ux1, dy = uy2 - uy1;
        // transform endpoints (TRANSLATESCALE / GENERIC: the PNG carries a device scale)
        double[] c = { ux1, uy1, ux2, uy2 };
        transform.transform(c, 0, c, 0, 2);
        double x1 = c[0], y1 = c[1], x2 = c[2], y2 = c[3];
        // STROKE_NORMALIZE (strokeHint != PURE); strokeState != THIN (explicit lw>0)
        x1 = Math.floor(x1 + normRoundingBias) + normPosition;
        y1 = Math.floor(y1 + normRoundingBias) + normPosition;
        x2 = Math.floor(x2 + normRoundingBias) + normPosition;
        y2 = Math.floor(y2 + normRoundingBias) + normPosition;
        // transformed linewidth: delta-transform of the perpendicular unit vector
        double ulen = pgLen(dx, dy);
        if (ulen == 0) { dx = ulen = 1; }
        double uvx = dy / ulen, uvy = -dx / ulen;
        // deltaTransform (no translation) of the vector (uvx,uvy)
        final double m00 = transform.getScaleX(), m10 = transform.getShearY();
        final double m01 = transform.getShearX(), m11 = transform.getScaleY();
        double tvx = uvx * m00 + uvy * m01;
        double tvy = uvx * m10 + uvy * m11;
        lw *= pgLen(tvx, tvy);
        lw = Math.max(lw, minPenSize);
        dx = x2 - x1; dy = y2 - y1;
        double dlen = pgLen(dx, dy);
        double udx, udy;
        if (dlen == 0) {
            if (cap == BasicStroke.CAP_BUTT) return true; // nothing to draw
            udx = lw; udy = 0;
        } else {
            udx = lw * dx / dlen; udy = lw * dy / dlen;
        }
        double px = x1 + udy / 2.0, py = y1 - udx / 2.0;
        if (cap == BasicStroke.CAP_SQUARE) {
            px -= udx / 2.0; py -= udy / 2.0;
            dx += udx; dy += udy;
        }
        // fillParallelogram(px, py, dx1=-udy, dy1=udx, dx2=dx, dy2=dy).
        // Solid => PgramAA (byte-exact); non-solid => general Renderer (like
        // the JDK's outrenderer.fillParallelogram routing, see
        // fill/drawRectFastPath).
        if (!(paint instanceof Color)) {
            rasterizePgram(px, py, -udy, udx, dx, dy);
            return true;
        }
        if (org.plantumlwasm.shim.sun_java2d.marlin.PgramAA
                .fillPgram(px, py, -udy, udx, dx, dy, covMask, W, H, covBbox)) {
            blendCovMask(covBbox[0], covBbox[1], covBbox[2], covBbox[3]);
        }
        return true;
    }

    private static double pgLen(double x, double y) {
        return (x == 0) ? Math.abs(y) : ((y == 0) ? Math.abs(x) : Math.sqrt(x * x + y * y));
    }

    @Override public void fillRect(int x, int y, int width, int height) {
        if (!BuildConfig.FORMAT_PNG) return;
        fillDeviceRect(x, y, width, height, rgbaOf(color));
    }

    @Override public void clearRect(int x, int y, int width, int height) {
        if (!BuildConfig.FORMAT_PNG) return;
        fillDeviceRect(x, y, width, height, 0x00000000);
    }

    @Override public void drawLine(int x1, int y1, int x2, int y2) {
        if (!BuildConfig.FORMAT_PNG) return;
        if (antialias && stroke instanceof BasicStroke
                && drawGeneralLineFastPath(x1, y1, x2, y2, (BasicStroke) stroke)) {
            return;
        }
        strokeMarlin(new java.awt.geom.Line2D.Double(x1, y1, x2, y2));
    }

    // ====================== text (FreeType) ======================

    @Override public void drawString(String text, int x, int y) { drawString(text, (float) x, (float) y); }

    @Override public void drawString(String text, float x, float y) {
        if (text == null || text.isEmpty() || font == null) return;
        // resolve() is user-aware (render-puml's `fonts` arg + class fallback
        // of a fonts.default=none build); for a built-in face, ftSlot() ==
        // the old ftSlotFor(resolveVariant(...)) - strictly equivalent. The
        // circled-char (UnusedSpace's mono probe) thus benefits from user
        // fonts instead of throwing on a zero-font build.
        final int slot = FontMetricsEmbed.resolve(font.getFamily(), font.getStyle()).ftSlot();
        // Size in pixels = font size x device scale (the transform carries the PNG scale).
        final double scale = avgScale(transform);
        final double size = font.getSize2D() * scale;

        // Origin (baseline) transformed to device space.
        double[] pt = { x, y };
        transform.transform(pt, 0, pt, 0, 1);
        double penX = pt[0];
        final double penY = pt[1];

        // Two distinct paths:
        //  - colorSet == false -> CIRCLED-CHAR (UnusedSpace): keeps the
        //    historical MONO bitmap rendering BYTE-FOR-BYTE (AA coverage
        //    would change the bbox detected by isPoint -> SVG coords would
        //    regress). White ink.
        //  - colorSet == true  -> PNG: antialiased GRAY glyph via the outline.
        if (!colorSet || !BuildConfig.FORMAT_PNG) {
            // circled-char (and any non-PNG build): historical MONO bitmap.
            drawStringMono(text, slot, size, (int) Math.round(penX), (int) Math.round(penY));
            return;
        }
        // Text taller than OutlineTextRenderer.THRESHHOLD (100 px) is not
        // drawn from glyph images: GlyphListPipe.drawString hands it to
        // OutlineTextRenderer, which fills the TextLayout outline with
        // antialiasing on (the text is antialiased here, as the glyph path
        // below assumes). pixelHeight as SunGraphics2D.checkFontInfo computes
        // it for an untransformed font (openjdk/jdk21u).
        if (pixelHeight() > 100) {
            final java.awt.font.TextLayout tl =
                    new java.awt.font.TextLayout(text, font, getFontRenderContext());
            final Shape outline = tl.getOutline(AffineTransform.getTranslateInstance(x, y));
            final boolean prevAntialias = antialias;
            antialias = true;
            fill(outline);
            antialias = prevAntialias;
            return;
        }
        final int rgba = rgbaOf(color);
        // FRACTIONAL pen, VERBATIM sun.font.GlyphList (openjdk/jdk25u@
        // jdk-25.0.5-ga): setFromString narrows the (double-transformed)
        // origin to FLOAT and adds 0.5f ("for consistent rounding to pixel
        // position"), each glyph blits at (int)Math.floor(gposx + gx) /
        // floor(gposy + gy) with gx=topLeftX(=bitmapLeft),
        // gy=topLeftY(=-bitmapTop), and the pen accumulates the strike's
        // FLOAT advances (gposx += getGlyphXAdvance). Per glyph this equals
        // the old round(pen)+offset (Math.round(x) IS floor(x+0.5)); the
        // upstream-faithful part is the FLOAT accumulation: the JDK pen can
        // drift from a double pen by a float ULP per glyph and flip a floor
        // on long strings. DriverTextG2d sets KEY_FRACTIONALMETRICS=ON, so
        // sun.font (TEXT_FM_ON) uses the unrounded FreeType linear advance.
        // Arabic: contextual presentation forms (ArabicShaping, Unicode 15
        // tables) then VISUAL order = reversed (RTL), like the raster CLI's
        // sun.font (joining + bidi). SVG keeps the logical chars (the browser
        // shapes); the RASTER must render the shaped glyphs. Presentation
        // forms have the SAME advance as the base forms (joining changes the
        // shape, not the advance) => width/layout unchanged. hasArabic ==
        // false => text unchanged (simple codepoint decoding).
        final int[] renderCps;
        if (ArabicShaping.hasArabic(text)) {
            final int[] shaped = ArabicShaping.shape(text);
            renderCps = new int[shaped.length];
            for (int j = 0; j < shaped.length; j++) renderCps[j] = shaped[shaped.length - 1 - j];
        } else {
            renderCps = new int[text.codePointCount(0, text.length())];
            int gi = 0;
            for (int i = 0; i < text.length(); ) {
                final int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                renderCps[gi++] = cp;
            }
        }
        // ROTATED text (DriverTextG2d orientation != 0: translate+rotate
        // before drawString, e.g. chart Y-axis label): the glyphs are
        // rendered WITH the 2x2 matrix by FreeType, verbatim
        // FreetypeFontScaler recipe (see drawStringTx). The straight path
        // stays strictly unchanged.
        final boolean rotated = transform.getShearX() != 0 || transform.getShearY() != 0;
        // Past 16384 points the scaler context keeps 16384 and its matrix
        // carries the rest, with fractional metrics (createScalerContextNative).
        final double fs = font.getSize2D();
        final boolean huge = Math.hypot(transform.getShearX() * fs, transform.getScaleY() * fs) > 16384;
        if (rotated || huge) {
            drawStringTx(renderCps, slot, pt[0], penY, rgba);
            return;
        }
        // GlyphList.setFromString verbatim: float origin + 0.5f bias.
        float gposx = (float) penX + 0.5f;
        final float gposy = (float) penY + 0.5f;
        // COMPLEX text (FontUtilities.isComplexText): the CLI falls back to
        // TextLayout(s, font, frc).draw (GlyphListPipe) -> paragraph bidi
        // (ported BidiBase + ubidi.icu) -> same-level components ->
        // ScriptRun itemization -> harfbuzz (jdk_shape) -> one
        // drawGlyphVector per component. ComplexText mirrors that chain;
        // blit = GlyphList.setFromGlyphVector verbatim, one +0.5f bias per
        // component (per upstream drawGlyphVector call).
        final char[] tchars = text.toCharArray();
        if (org.plantumlwasm.shim.sun_font.FontUtilities.isComplexText(tchars, 0, tchars.length)) {
            // ptSize (device) = user size x devScale, hb/strike side; the
            // returned positions and component origins are USER units
            // (upstream contract, see ComplexText.layout). Device mapping =
            // dtx: positions x scale (setupGlyphImages), component origin
            // through the full transform (TextLine.draw's drawGlyphVector
            // point), one +0.5f bias per component.
            final float devSc = (float) scale;
            final org.plantumlwasm.shim.font.ComplexText.Shaped shaped =
                    org.plantumlwasm.shim.font.ComplexText.layout(
                            FontMetricsEmbed.resolve(font.getFamily(), font.getStyle()),
                            text, (float) size, devSc);
            for (int g = 0; g < shaped.count(); g++) {
                final int gid = shaped.gids[g];
                if (gid == 0xFFFF) continue;   // INVISIBLE_GLYPH_ID
                final float gposC = (float) (penX + devSc * shaped.compLoc[g]) + 0.5f;
                blitGlyphGray(slot, gid, size,
                        gposC + (float) (devSc * shaped.posX[g]),
                        gposy + (float) (devSc * shaped.posY[g]), rgba);
            }
            return;
        }
        for (int j = 0; j < renderCps.length; j++) {
            // gid 0 = .notdef: renders the DejaVu box (see unicode-002/003,
            // the CLI draws the .notdef for a character absent from the font).
            final int gid = FreetypeBridge.ftGetGlyphIndex(slot, renderCps[j]);
            // sun.font.FontUtilities.isIgnorableWhitespace + isDefaultIgnorable
            // (openjdk/jdk25u@jdk-25.0.5-ga): TrueTypeGlyphMapper
            // .getGlyphFromCMAP maps these codepoints onto INVISIBLE_GLYPH_ID
            // BEFORE the cmap lookup -> null rendering AND advance, whatever
            // gid the font has. The OTHER controls (U+0008 \b...) keep the
            // .notdef box like the ref (json-012 "a[box]b"). Same rule on
            // the measuring side in SfntlyFontStrike.getCodePointAdvance.
            // isDefaultIgnorable covers U+00AD (soft hyphen): jlatexmath puts
            // \Omega there (SymbolMapping ch="173" of jlm_cmr10) -> the CLI
            // does NOT draw Omega (reserved space, invisible glyph), seen on
            // math-003.
            final int cp0 = renderCps[j];
            if (isIgnorableWhitespace(cp0) || isDefaultIgnorable(cp0)) continue;
            // 8-bpp GRAY glyph (FreeType smooth module, JDK getGlyphImage
            // flags): 0..255 coverage blitted through the byte-exact MaskFill.
            gposx += blitGlyphGray(slot, gid, size, gposx, gposy, rgba);
        }
    }

    /** SunGraphics2D.checkFontInfo's pixelHeight for an untransformed font
     *  (openjdk/jdk21u): the device Y scale (with the X shear folded in) times
     *  the point size when the transform scales, the point size otherwise,
     *  rounded half up. */
    private int pixelHeight() {
        final double ptSize = font.getSize2D();
        final int type = transform.getType();
        if ((type & ~AffineTransform.TYPE_TRANSLATION) != 0) {
            final double shearx = transform.getShearX();
            double scaley = transform.getScaleY();
            if (shearx != 0) scaley = Math.sqrt(shearx * shearx + scaley * scaley);
            return (int) (Math.abs(scaley * ptSize) + 0.5);
        }
        return (int) ((float) ptSize + 0.5);
    }

    /** Text under a ROTATED transform, faithful to sun.font
     *  (openjdk/jdk25u@jdk-25.0.5-ga):
     *  - createScalerContextNative: dmat = columns of glyphTx (devTx x font
     *    size), ptsz = hypot(dmat[2], dmat[3]), FreeType F16.16 matrix =
     *    FloatToFTFixed((float)(dmat[i]/ptsz)) with yx/xy NEGATED (device Y
     *    goes down, FreeType Y goes up) - the C cast truncation is
     *    reproduced by (int)((float)v * 65536f);
     *  - getGlyphImageNativeInternal (AA_ON + FM_ON), freetypeScaler.c
     *    verbatim: advh = FTFixedToFloat(linearHoriAdvance) (FLOAT),
     *    advanceX = advh * FTFixedToFloat(transform.xx),
     *    advanceY = -(advh * FTFixedToFloat(transform.yx)) - all float ops;
     *  - GlyphList verbatim: float gpos with the +0.5f start bias, blit at
     *    floor(gpos + topLeft), float advance accumulation - same math as
     *    the straight path (per glyph it equals the historical
     *    round(pen)+topLeft). */
    /** freetypeScaler.c TOO_LARGE(a, b): abs((int)(a / b)) > 32766. */
    private static boolean tooLarge(double a, double b) {
        return Math.abs((int) (a / b)) > 32766;
    }

    private void drawStringTx(int[] renderCps, int slot, double penX0, double penY0, int rgba) {
        final double fsize = font.getSize2D();
        final double d0 = transform.getScaleX() * fsize;
        final double d1 = transform.getShearY() * fsize;
        final double d2 = transform.getShearX() * fsize;
        final double d3 = transform.getScaleY() * fsize;
        double ptsz = Math.hypot(d2, d3);
        if (ptsz < 1.0) ptsz = 1.0;
        if (ptsz > 16384) ptsz = 16384;
        final int ptsz26_6 = (int) (ptsz * 64);
        // TOO_LARGE: no scaler context, so every glyph is the null glyph
        // image (nothing drawn, no advance).
        if (tooLarge(d0, ptsz) || tooLarge(d1, ptsz) || tooLarge(d2, ptsz) || tooLarge(d3, ptsz)) return;
        final int xx =  (int) ((float) (d0 / ptsz) * 65536f);
        final int yx = -(int) ((float) (d1 / ptsz) * 65536f);
        final int xy = -(int) ((float) (d2 / ptsz) * 65536f);
        final int yy =  (int) ((float) (d3 / ptsz) * 65536f);
        // FTFixedToFloat(transform.xx/yx) verbatim (float divisions).
        final float fxx = xx / 65536.0f, fyx = yx / 65536.0f;
        float gposx = (float) penX0 + 0.5f, gposy = (float) penY0 + 0.5f;
        final int srcA = (rgba >>> 24) & 0xff;
        for (int j = 0; j < renderCps.length; j++) {
            final int cp0 = renderCps[j];
            if (isIgnorableWhitespace(cp0) || isDefaultIgnorable(cp0)) continue;
            final int gid = FreetypeBridge.ftGetGlyphIndex(slot, cp0);
            final int totalBytes = FreetypeBridge.ftRenderGlyphGrayTx(slot, gid, ptsz26_6, xx, xy, yx, yy);
            if (totalBytes < 20) continue;
            final byte[] buf = new byte[totalBytes];
            FreetypeBridge.bridgeFtOut(Address.ofData(buf).toInt(), FreetypeBridge.ftOutputBuf(), totalBytes);
            final int bitmapLeft = readInt(buf, 0);
            final int bitmapTop  = readInt(buf, 4);
            final int w          = readInt(buf, 8);
            final int h          = readInt(buf, 12);
            final float advh     = readInt(buf, 16) / 65536.0f;   // FTFixedToFloat
            final int left = (int) Math.floor(gposx + bitmapLeft);
            final int top  = (int) Math.floor(gposy - bitmapTop);
            for (int by = 0; by < h; by++) {
                for (int bx = 0; bx < w; bx++) {
                    final int cov = buf[20 + by * w + bx] & 0xff;
                    if (cov == 0) continue;
                    final int a = (srcA == 255) ? cov : (srcA * cov + 127) / 255;
                    blendPixel(left + bx, top + by, rgba, a);
                }
            }
            gposx += advh * fxx;
            gposy += -(advh * fyx);   // float ops, freetypeScaler.c advanceX/Y verbatim
        }
    }

    /**
     * Blits a gray glyph at the sun.font origin (floor(gposx+bitmapLeft),
     * floor(gposy-bitmapTop), the +0.5f GlyphList bias already carried by
     * gpos) and returns its FLOAT advance (FTFixedToFloat of the FreeType
     * linear advance) for the float pen accumulation. If the gray
     * rasterization fails (empty glyph / FT error), falls back to the
     * advance alone (no pixel painted).
     */
    // VERBATIM sun.font.FontUtilities.isIgnorableWhitespace / isDefaultIgnorable
    // (openjdk/jdk25u@jdk-25.0.5-ga FontUtilities.java) - codepoints mapped
    // onto INVISIBLE_GLYPH_ID by TrueTypeGlyphMapper.getGlyphFromCMAP
    // (raw=false).
    private static boolean isIgnorableWhitespace(int ch) {
        return (ch >= 0x0009 && ch <= 0x000d)
            || ch == 0x0085
            || ch == 0x2028
            || ch == 0x2029;
    }

    public static boolean isDefaultIgnorable(int charCode) {
        if (charCode < 0x00AD) {
            return false;
        }
        int plane = charCode >> 16;
        if (plane == 0) {
            // basic multilingual plane (BMP)
            int page = charCode >> 8;
            switch (page) {
                case 0x00: return (charCode == 0x00AD);
                case 0x03: return (charCode == 0x034F);
                case 0x06: return (charCode == 0x061C);
                case 0x17: return (charCode >= 0x17B4 && charCode <= 0x17B5);
                case 0x18: return (charCode >= 0x180B && charCode <= 0x180E);
                case 0x20: return (charCode >= 0x200B && charCode <= 0x200F) ||
                                  (charCode >= 0x202A && charCode <= 0x202E) ||
                                  (charCode >= 0x2060 && charCode <= 0x206F);
                case 0xFE: return (charCode >= 0xFE00 && charCode <= 0xFE0F) ||
                                  (charCode == 0xFEFF);
                case 0xFF: return (charCode >= 0xFFF0 && charCode <= 0xFFF8);
                default: return false;
            }
        } else {
            // other planes
            switch (plane) {
                case 0x01: return (charCode >= 0x1D173 && charCode <= 0x1D17A);
                case 0x0E: return (charCode >= 0xE0000 && charCode <= 0xE0FFF);
                default: return false;
            }
        }
    }

    private float blitGlyphGray(int slot, int gid, double size, float gposx, float gposy, int rgba) {
        // gposx/gposy already carry GlyphList's +0.5f bias (set once by the
        // caller). FM=OFF (integer metrics, JDK default) => HINTED glyph (TT
        // bytecode) rendered at phase 0, blitted at the floor(gpos) bucket
        // (grid-fitted glyph constant within a bucket - JVM 25 probe);
        // FM=ON (set by DriverTextG2d) => UNHINTED glyph.
        final int totalBytes;
        if (fractionalMetrics) {
            totalBytes = FreetypeBridge.ftRenderGlyphGray(slot, gid, size);
        } else {
            // HINTED glyph at phase 0, like the JDK FreetypeFontScaler under
            // INTEGER metrics (the glyph is constant within each pixel
            // bucket - verified by a JVM 25 probe).
            totalBytes = FreetypeBridge.ftRenderGlyphGrayHinted(slot, gid, size, 0, 0);
        }
        if (totalBytes >= 16) {
            final byte[] buf = new byte[totalBytes];
            FreetypeBridge.bridgeFtOut(Address.ofData(buf).toInt(), FreetypeBridge.ftOutputBuf(), totalBytes);
            final int bitmapLeft = readInt(buf, 0);
            final int bitmapTop  = readInt(buf, 4);
            final int w          = readInt(buf, 8);
            final int h          = readInt(buf, 12);
            // Blit origin, GlyphList verbatim: floor(gposx + topLeftX) /
            // floor(gposy + topLeftY) with the +0.5f start bias already in
            // gpos (topLeftX=bitmapLeft, topLeftY=-bitmapTop). Equal to the
            // historical round(pen)+offset per glyph; only the float pen
            // accumulation can differ from the old double pen.
            final int left = (int) Math.floor(gposx + bitmapLeft);
            final int top  = (int) Math.floor(gposy - bitmapTop);
            final int srcA = (rgba >>> 24) & 0xff;
            for (int by = 0; by < h; by++) {
                for (int bx = 0; bx < w; bx++) {
                    final int cov = buf[16 + by * w + bx] & 0xff; // coverage 0..255
                    if (cov == 0) continue;
                    // effective alpha = coverage x ink alpha (MaskFill:
                    // SrcOverNoEa modulates the coverage by the source
                    // alpha). For opaque ink (the normal text case) it stays
                    // = coverage.
                    final int a = (srcA == 255) ? cov : (srcA * cov + 127) / 255;
                    blendPixel(left + bx, top + by, rgba, a);
                }
            }
        }
        // FM=ON: fractional linear advance (sun.font TEXT_FM_ON), plantuml
        // path unchanged. FM=OFF (ditaa, multi-glyph): the strike's
        // GRID-FITTED advance, like GlyphList under INTEGER metrics (gray
        // target when aa on, mono otherwise). The circled-char (1 glyph)
        // does not depend on it.
        if (!fractionalMetrics) {
            final int adv26 = FreetypeBridge.ftGetHintedAdvance26_6(slot, gid, size, antialias ? 0 : 1);
            if (adv26 >= 0) return adv26 / 64.0f;   // FT26Dot6ToFloat verbatim
        }
        final int adv = FreetypeBridge.ftGetAdvance16_16(slot, gid, size);
        return adv / 65536.0f; // FTFixedToFloat verbatim (sun.font FM=ON)
    }

    /** MONO bitmap rendering of the circled-char path (UnusedSpace), white
     *  ink. */
    private void drawStringMono(String text, int slot, double size, int penX, int penY) {
        for (int i = 0; i < text.length(); ) {
            final int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            final int gid = FreetypeBridge.ftGetGlyphIndex(slot, cp);
            if (gid == 0) continue;
            final int totalBytes = FreetypeBridge.ftRenderGlyphBitmap(slot, gid, size);
            if (totalBytes < 16) {
                final int adv0 = FreetypeBridge.ftGetAdvance16_16(slot, gid, size);
                penX += (adv0 + 32768) >> 16;
                continue;
            }
            final byte[] buf = new byte[totalBytes];
            FreetypeBridge.bridgeFtOut(Address.ofData(buf).toInt(), FreetypeBridge.ftOutputBuf(), totalBytes);
            final int bitmapLeft = readInt(buf, 0);
            final int bitmapTop  = readInt(buf, 4);
            final int w          = readInt(buf, 8);
            final int h          = readInt(buf, 12);
            final int top  = penY - bitmapTop;
            final int left = penX + bitmapLeft;
            for (int by = 0; by < h; by++)
                for (int bx = 0; bx < w; bx++)
                    if (buf[16 + by * w + bx] != 0)
                        target.setRGB(left + bx, top + by, 0xFFFFFFFF);
            final int adv = FreetypeBridge.ftGetAdvance16_16(slot, gid, size);
            penX += (adv + 32768) >> 16;
        }
    }

    // fill(Shape) and the outline of draw(Shape)/drawLine (produced by
    // MarlinStroke) go through rasterizeMarlin -> Marlin Renderer
    // (analytic per-cell alpha coverage, byte-identical to the JDK's
    // sun.java2d.marlin.Renderer) -> MaskFill blit.
    // See docs/formats.md (PNG) and tests/verify_marlin_renderer.java.

    // ====================== Paint ======================

    private int paintRgbaAt(int x, int y) {
        if (paint instanceof Color) return rgbaOf((Color) paint);
        if (paint instanceof GradientPaint) {
            // Byte-exact rendering via the java.awt.GradientPaintContext port
            // (interp[257] + position mapping). Context rebuilt whenever the
            // paint OR the device transform changes.
            if (gpCtx == null || gpCtxPaint != paint || !transform.equals(gpCtxXform)) {
                gpCtx = new GradientPaintCtx((GradientPaint) paint, transform);
                gpCtxPaint = paint;
                gpCtxXform = new AffineTransform(transform);
            }
            return gpCtx.colorAt(x, y);
        }
        if (paint instanceof java.awt.LinearGradientPaint) {
            resolveLinearGradient();
            if (lgFastCtx != null) return lgFastCtx.colorAt(x, y);
            return lgpCtx.indexIntoGradientsArrays(lgpCtx.gAt(x, y));
        }
        // TexturePaint / unknown Paint: NO reachable producer in the pinned
        // jar (managePattern is the only TexturePaint constructor and no
        // UPattern producer exists in 1.2026.6 - verified by reference scan,
        // tracker E6). Loud failure instead of the historical silent black:
        // if an upstream bump ever wires a producer, the divergence shows as
        // a crash diagram, not as silently wrong pixels.
        throw new UnsupportedOperationException(
                "unsupported Paint in raster pipeline: " + paint.getClass().getName());
    }

    /** createContext routing of the LinearGradientPaint shim (see the lg* fields). */
    private void resolveLinearGradient() {
        if (lgCtxPaint == paint && transform.equals(lgCtxXform)) return;
        // Types referenced as java.awt.*: real ones at javac time, shims
        // RENAMED to java.awt.* at TeaVM link time (an instanceof on the shim
        // name would test a distinct class and miss, seen with Diag: the
        // runtime class is java.awt.LinearGradientPaint).
        final var lp = (java.awt.LinearGradientPaint) paint;
        final float[] fr = lp.getFractions();          // normalized (0/1 inserted)
        final java.awt.Color[] cols = lp.getColors();
        final var cyc = lp.getCycleMethod();
        final var sp = lp.getStartPoint();
        final var ep = lp.getEndPoint();
        if (fr.length == 2
                && cyc != java.awt.MultipleGradientPaint.CycleMethod.REPEAT) {
            final boolean cyclic =
                    cyc != java.awt.MultipleGradientPaint.CycleMethod.NO_CYCLE;
            lgFastCtx = new GradientPaintCtx(new GradientPaint(
                    (float) sp.getX(), (float) sp.getY(), cols[0],
                    (float) ep.getX(), (float) ep.getY(), cols[1], cyclic), transform);
            lgpCtx = null;
        } else {
            final int[] argb = new int[cols.length];
            for (int i = 0; i < argb.length; i++) argb[i] = cols[i].getRGB();
            final double[] m = new double[6];
            transform.getMatrix(m);
            lgpCtx = new LinearGradientPaintCtx(sp.getX(), sp.getY(), ep.getX(), ep.getY(),
                    fr, argb,
                    cyc == java.awt.MultipleGradientPaint.CycleMethod.NO_CYCLE
                            ? LinearGradientPaintCtx.NO_CYCLE
                            : cyc == java.awt.MultipleGradientPaint.CycleMethod.REFLECT
                                    ? LinearGradientPaintCtx.REFLECT
                                    : LinearGradientPaintCtx.REPEAT,
                    LinearGradientPaintCtx.SRGB, m);
            lgFastCtx = null;
        }
        lgCtxPaint = paint;
        lgCtxXform = new AffineTransform(transform);
    }

    private static int lerp(int a, int b, double t) {
        int v = (int) Math.round(a + (b - a) * t);
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    // ====================== blend / pixels ======================

    private static int rgbaOf(Color c) {
        if (c == null) return 0xFF000000;
        return (c.getAlpha() << 24) | (c.getRed() << 16) | (c.getGreen() << 8) | c.getBlue();
    }

    /**
     * MUL8(a,b) BYTE-EXACT (OpenJDK native/libawt/java2d/loops/AlphaMath.c,
     * initAlphaTables): the table mul8table[a][b] is filled with
     * `inc = (a<<16)+(a<<8)+a` (= a*0x10101 ≈ a*2^24/255) ; `val = inc*b + 2^23` ;
     * `mul8table[a][b] = val >> 24`. That is round(a*b/255) in fixed point -
     * DISTINCT from (a*b+127)/255 (the 0x10101 table diverges by 1 LSB for
     * some (a,b)). The MaskFill blend applies TWO separate MUL8 then adds
     * (see blendPixel), NOT a single rounding - that was the source of the
     * residual delta-1 on AA edges.
     */
    private static int mul8(int a, int b) {
        int inc = (a << 16) + (a << 8) + a;        // a * 0x10101
        return ((inc * b) + (1 << 23)) >>> 24;     // (inc*b + 2^23) / 2^24
    }

    /**
     * BYTE-EXACT SrcOver blend: VERBATIM unrolling of DEFINE_ALPHA_MASKFILL
     * (AlphaMacros.h + AlphaMath.c's DIV8, jdk-25.0.5-ga) for TYPE=IntArgb NON
     * premultiplied, STRATEGY=4ByteArgb, SrcOver rule, opaque ink (srcA=255)
     * and alpha coverage (=pathA). Translucent ink: alpha arrives already
     * modulated by srcA - a mapping equivalent to the macro as long as only
     * one of the two factors is < 255 (the translucent ink x partial
     * coverage x translucent dst case would accumulate the roundings
     * differently; no path exercises it).
     */
    private void blendPixel(int x, int y, int srcRgba, int alpha) {
        if (x < 0 || x >= W || y < 0 || y >= H) return;
        if (hasClip && (x < clipX0 || x >= clipX1 || y < clipY0 || y >= clipY1)) return;
        if (clipMask != null && clipMask[y * W + x] == 0) return;
        if (alpha <= 0) return;
        if (alpha > 255) alpha = 255;
        // GENERAL unrolling of the macro (dst of any alpha). On opaque dst
        // (PNG canvas): resA = a + (255-a) = 255, no division => reduces
        // bit-for-bit to the old two-MUL8-then-sum formula (corpus intact).
        // NON-opaque dst = DriverShadowedG2d's transparent ARGB offscreen
        // (shadows): NON-premultiplied storage => DivideAndStore4ByteArgbComps
        // = DIV8(res, resA) - without it the RGB channels stayed
        // premultiplied (darkened shadow edges, delta <= 37 measured on
        // skinparam shadowing).
        final int dst = target.getRGB(x, y);
        final int da = (dst >>> 24) & 0xff;
        final int sr = (srcRgba >> 16) & 0xff;
        final int sg = (srcRgba >> 8) & 0xff;
        final int sb = srcRgba & 0xff;
        final int srcF = alpha;
        final int dstF = 255 - alpha;
        int resA, or, og, ob;
        if (srcF == 255) {
            resA = 255; or = sr; og = sg; ob = sb;
        } else {
            resA = srcF;
            or = mul8(srcF, sr); og = mul8(srcF, sg); ob = mul8(srcF, sb);
        }
        if (dstF != 0) {
            final int dstA = mul8(dstF, da);
            resA += dstA;
            if (dstA != 0) {
                int tr = (dst >> 16) & 0xff, tg = (dst >> 8) & 0xff, tb = dst & 0xff;
                if (dstA != 255) {
                    tr = mul8(dstA, tr); tg = mul8(dstA, tg); tb = mul8(dstA, tb);
                }
                or += tr; og += tg; ob += tb;
            }
        }
        if (resA != 0 && resA < 255) {
            or = div8(or, resA); og = div8(og, resA); ob = div8(ob, resA);
        }
        target.setRGB(x, y, (resA << 24) | (or << 16) | (og << 8) | ob);
    }

    /**
     * VERBATIM div8table (AlphaMath.c initAlphaTables, jdk-25.0.5-ga): DIV8(a,b) =
     * div8table[b][a]; for b>0: inc = ((0xff<<24) + b/2)/b; entry a<b =
     * ((1<<23) + a*inc) >> 24; a>=b = 255 (clip).
     */
    private static int div8(int a, int b) {
        if (a >= b) return 255;
        final long inc = ((0xffL << 24) + b / 2) / b;
        return (int) (((1L << 23) + a * inc) >> 24);
    }

    private void fillDeviceRect(int x, int y, int width, int height, int rgba) {
        int a = (rgba >>> 24) & 0xff;
        for (int yy = y; yy < y + height; yy++)
            for (int xx = x; xx < x + width; xx++)
                blendPixel(xx, yy, rgba, a);
    }

    private static double avgScale(AffineTransform t) {
        double sx = Math.hypot(t.getScaleX(), t.getShearY());
        double sy = Math.hypot(t.getShearX(), t.getScaleY());
        double s = (sx + sy) / 2.0;
        return s <= 0 ? 1.0 : s;
    }

    private static int readInt(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    // ====================== drawImage (sprites raster) ======================

    @Override public boolean drawImage(Image img, int x, int y, ImageObserver o) {
        // Raster <img:> embed path (DriverImageG2d -> PortableImageTeaVM.
        // getBufferedImage -> our int[] shim): SrcOver blit at coordinates
        // TRANSLATED by the current transform (DriverImageG2d passes
        // user-space x/y, like the real g2d.drawImage). Byte-identical with
        // the OpenJDK libjavajpeg decoder (img-jpeg api cases).
        if (!BuildConfig.FORMAT_PNG || !(img instanceof java.awt.image.BufferedImage)) return true;
        final java.awt.image.BufferedImage bi = (java.awt.image.BufferedImage) img;
        final double[] pt = {x, y};
        transform.transform(pt, 0, pt, 0, 1);
        final int dx = (int) Math.round(pt[0]), dy = (int) Math.round(pt[1]);
        final int bw = bi.getWidth(), bh = bi.getHeight();
        for (int sy = 0; sy < bh; sy++) {
            final int ty = dy + sy;
            if (ty < 0 || ty >= H) continue;
            if (hasClip && (ty < clipY0 || ty >= clipY1)) continue;
            for (int sx = 0; sx < bw; sx++) {
                final int tx = dx + sx;
                if (tx < 0 || tx >= W) continue;
                if (hasClip && (tx < clipX0 || tx >= clipX1)) continue;
                if (clipMask != null && clipMask[ty * W + tx] == 0) continue;
                final int argb = bi.getRGB(sx, sy);
                final int a = (argb >>> 24) & 0xff;
                if (a == 0) continue;
                if (a == 0xff) { target.setRGB(tx, ty, argb); continue; }
                final int drgb = target.getRGB(tx, ty);
                // Same arithmetic as blendPixel (TWO MUL8 with the 0x10101
                // table then sum, byte-exact SrcOver MaskBlit) - no combined
                // (x*a+127)/255, which diverges by 1 LSB (see the mul8
                // comment).
                final int inv = 255 - a;
                final int r = mul8(a, (argb >> 16) & 0xff) + mul8(inv, (drgb >> 16) & 0xff);
                final int g = mul8(a, (argb >> 8) & 0xff) + mul8(inv, (drgb >> 8) & 0xff);
                final int b = mul8(a, argb & 0xff) + mul8(inv, drgb & 0xff);
                target.setRGB(tx, ty, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
        return true;
    }

    // ====================== hints ======================

    @Override public void setRenderingHint(Key hintKey, Object hintValue) {
        if (hintKey == RenderingHints.KEY_ANTIALIASING) {
            antialias = (hintValue != RenderingHints.VALUE_ANTIALIAS_OFF);
        } else if (hintKey == RenderingHints.KEY_FRACTIONALMETRICS) {
            fractionalMetrics = (hintValue == RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
    }
    @Override public Object getRenderingHint(Key hintKey) {
        if (hintKey == RenderingHints.KEY_ANTIALIASING) {
            return antialias ? RenderingHints.VALUE_ANTIALIAS_ON
                             : RenderingHints.VALUE_ANTIALIAS_OFF;
        } else if (hintKey == RenderingHints.KEY_FRACTIONALMETRICS) {
            return fractionalMetrics ? RenderingHints.VALUE_FRACTIONALMETRICS_ON
                                     : RenderingHints.VALUE_FRACTIONALMETRICS_OFF;
        }
        return null;
    }
    @Override public void setRenderingHints(Map<?, ?> hints) {
        if (hints != null && hints.containsKey(RenderingHints.KEY_ANTIALIASING)) {
            antialias = (hints.get(RenderingHints.KEY_ANTIALIASING) != RenderingHints.VALUE_ANTIALIAS_OFF);
        }
        if (hints != null && hints.containsKey(RenderingHints.KEY_FRACTIONALMETRICS)) {
            fractionalMetrics = (hints.get(RenderingHints.KEY_FRACTIONALMETRICS) == RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
    }
    @Override public void addRenderingHints(Map<?, ?> hints) {
        if (hints != null && hints.containsKey(RenderingHints.KEY_ANTIALIASING)) {
            antialias = (hints.get(RenderingHints.KEY_ANTIALIASING) != RenderingHints.VALUE_ANTIALIAS_OFF);
        }
        if (hints != null && hints.containsKey(RenderingHints.KEY_FRACTIONALMETRICS)) {
            fractionalMetrics = (hints.get(RenderingHints.KEY_FRACTIONALMETRICS) == RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
    }
    /** Real snapshot of the carried hints: TeXIcon.paintIcon (jlatexmath)
     *  does save/restore (getRenderingHints then setRenderingHints) around
     *  its AA ON pass; returning null left AA STUCK after the icon. */
    @Override public RenderingHints getRenderingHints() {
        RenderingHints h = new RenderingHints(null);
        h.put(RenderingHints.KEY_ANTIALIASING,
                antialias ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        h.put(RenderingHints.KEY_FRACTIONALMETRICS,
                fractionalMetrics ? RenderingHints.VALUE_FRACTIONALMETRICS_ON
                                  : RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        return h;
    }

    // ====================== stubs ======================

    @Override public Graphics create() {
        // JDK contract: COPY of the state (transform/clip/paint/stroke/font/
        // hints), shared raster. `return this` was a latent trap: a driver
        // doing g.create().translate(...) would have corrupted our shared
        // state (no upstream driver does it today - verified on jar 1.2026.6
        // - but the contract is cheap to honor).
        final RasterGraphics2D g = new RasterGraphics2D(target);
        g.transform = new AffineTransform(transform);
        g.color = color; g.paint = paint; g.colorSet = colorSet;
        g.stroke = stroke; g.font = font; g.composite = composite;
        g.antialias = antialias; g.fractionalMetrics = fractionalMetrics;
        g.hasClip = hasClip;
        g.clipX0 = clipX0; g.clipY0 = clipY0; g.clipX1 = clipX1; g.clipY1 = clipY1;
        return g;
    }
    @Override public void setPaintMode() {}
    @Override public void setXORMode(Color c1) {}
    @Override public FontMetrics getFontMetrics(Font f) {
        // Like SunGraphics2D: the metrics come from FontDesignMetrics (our
        // VERBATIM sun_font port, backed by sfntly). Consumed by
        // DriverTextG2d's STRIKE style (getDescent) and printWatermark
        // (getStringBounds) - the historical null stub crashed every png
        // render with struck-through text (sequence-036). FULL DELEGATION to
        // the port through the bridge's primitive accessors (no arithmetic
        // rewritten here: a first handwritten draft had diverged by 1 px on
        // the descent, 0.5 rounding vs the JDK's 0.95f roundingUpValue). The
        // two worlds only meet through String/int invocations (shim-FQN
        // checkcast constants are not remapped by TeaVM -> CCE).
        // getStringBounds/getLineMetrics: NO override - the VERBATIM base
        // (java.awt.FontMetrics shim) routes font.getStringBounds ->
        // FontDesignMetricsBridge.stringBounds -> port (same bytes as the
        // CLI).
        final Font ff = (f != null) ? f : new Font("Dialog", Font.PLAIN, 12);
        final String fam = ff.getFamily();
        final int style = ff.getStyle();
        // FLOAT size (getSize() truncated ditaa FontMeasurer's deriveFont
        // x.5: ascent off by 1 px at fractional sizes); the g2d's current
        // FRC is FROZEN into the returned FontMetrics, like
        // SunGraphics2D.getFontMetrics (fm OFF => grid-fitted stringWidth).
        final float size = ff.getSize2D();
        final boolean fmHint = fractionalMetrics, aaHint = antialias;
        return new FontMetrics(ff) {
            @Override public int getAscent() {
                return org.plantumlwasm.shim.sun_font.FontDesignMetricsBridge.awtAscent(fam, style, size, fmHint, aaHint);
            }
            @Override public int getDescent() {
                return org.plantumlwasm.shim.sun_font.FontDesignMetricsBridge.awtDescent(fam, style, size, fmHint, aaHint);
            }
            @Override public int getLeading() {
                return org.plantumlwasm.shim.sun_font.FontDesignMetricsBridge.awtLeading(fam, style, size, fmHint, aaHint);
            }
            @Override public int stringWidth(String s) {
                return org.plantumlwasm.shim.sun_font.FontDesignMetricsBridge.awtStringWidth(fam, style, size, s, fmHint, aaHint);
            }
        };
    }
    @Override public void copyArea(int x, int y, int width, int height, int dx, int dy) {}
    @Override public void drawRoundRect(int x, int y, int width, int height, int aw, int ah) {}
    @Override public void fillRoundRect(int x, int y, int width, int height, int aw, int ah) {}
    @Override public void drawOval(int x, int y, int width, int height) {}
    @Override public void fillOval(int x, int y, int width, int height) {}
    @Override public void drawArc(int x, int y, int width, int height, int sa, int ae) {}
    @Override public void fillArc(int x, int y, int width, int height, int sa, int ae) {}
    @Override public void drawPolyline(int[] xPoints, int[] yPoints, int nPoints) {}
    @Override public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) {}
    @Override public void fillPolygon(int[] xPoints, int[] yPoints, int nPoints) {}
    @Override public void drawRect(int x, int y, int width, int height) {}
    @Override public void drawString(AttributedCharacterIterator it, int x, int y) {}
    @Override public boolean drawImage(Image img, int x, int y, int w, int h, ImageObserver o) { return true; }
    @Override public boolean drawImage(Image img, int x, int y, Color bg, ImageObserver o) { return true; }
    @Override public boolean drawImage(Image img, int x, int y, int w, int h, Color bg, ImageObserver o) { return true; }
    @Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, ImageObserver o) { return true; }
    @Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2, Color bg, ImageObserver o) { return true; }
    @Override public void dispose() {}
    @Override public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) { return true; }
    @Override public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) {}
    @Override public void drawRenderedImage(RenderedImage img, AffineTransform xform) {}
    @Override public void drawRenderableImage(RenderableImage img, AffineTransform xform) {}
    @Override public void drawString(AttributedCharacterIterator it, float x, float y) {}
    @Override public void drawGlyphVector(GlyphVector g, float x, float y) {}
    @Override public boolean hit(Rectangle rect, Shape s, boolean onStroke) { return false; }
    @Override public GraphicsConfiguration getDeviceConfiguration() { return null; }
    @Override public void setBackground(Color color) {}
    @Override public Color getBackground() { return null; }
    @Override public FontRenderContext getFontRenderContext() { return new FontRenderContext(null, false, false); }
}
