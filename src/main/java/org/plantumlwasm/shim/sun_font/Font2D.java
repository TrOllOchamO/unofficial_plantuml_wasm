// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/Font2D.java sha256:7921150556232ab7 [nodiff: parts ported]
// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.Font2D.
 *
 * OpenJDK's Font2D is 573 LOC dedicated to strike caching + descriptor
 * management + style synthesis + glyph-table lookup. None of that caching
 * logic affects the numbers returned by FontDesignMetrics.getSimpleBounds
 * - that method only needs `getStrike(Font, FRC)` to return a FontStrike
 * whose getFontMetrics() and getCodePointAdvance(int) behave correctly.
 *
 * So this shim keeps only the methods FontDesignMetrics / Font /
 * FontLineMetrics actually call, and defers everything else to subclasses
 * (our com.example.plantuml.embed.SfntlyFont2D, backed by sfntly).
 */
/*
 * Copyright (c) 2003, 2025, Oracle and/or its affiliates. All rights reserved.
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
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt.Font;
import org.plantumlwasm.shim.java_awt.font.FontRenderContext;
import org.plantumlwasm.shim.java_awt_geom.AffineTransform;

public abstract class Font2D {

    public static final int FONT_CONFIG_RANK   = 2;
    public static final int JRE_RANK           = 2;
    public static final int TTF_RANK           = 3;
    public static final int TYPE1_RANK         = 4;
    public static final int NATIVE_RANK        = 5;
    public static final int UNKNOWN_RANK       = 6;
    public static final int DEFAULT_RANK       = 4;

    public static final int FWIDTH_NORMAL = 5;
    public static final int FWEIGHT_NORMAL = 400;
    public static final int FWEIGHT_BOLD   = 700;

    /** Style synthesis flags - unused on our metrics path but kept for API parity. */
    public static final int FSTYLE_PLAIN      = 0;
    public static final int FSTYLE_BOLD       = 1;
    public static final int FSTYLE_ITALIC     = 2;
    public static final int FSTYLE_BOLDITALIC = 3;

    public Font2DHandle handle;

    public abstract FontStrike getStrike(Font font, FontRenderContext frc);

    /** OpenJDK's overload that takes the full strike descriptor. Our path
     *  never builds one - delegate to the simpler form. */
    public FontStrike getStrike(Font font, AffineTransform devTx,
                                int aa, int fm) {
        return getStrike(font, (FontRenderContext) null);
    }

    /** Called from java.awt.Font.defaultLineMetrics to populate an 8-slot
     *  metrics array (ascent / descent / leading / height / strikethrough
     *  offset+thickness / underline offset+thickness). */
    public void getFontMetrics(Font font, AffineTransform at,
                               Object aaHint, Object fmHint,
                               float[] metrics) {
        // VERBATIM upstream Font2D.getFontMetrics (openjdk/jdk25u@
        // jdk-25.0.5-ga): [0..2] = ascent/descent/leading, [3] = MAX ADVANCE
        // (not height - the old shim put a+d+l there), then the style
        // metrics [4..7] via the overridable getStyleMetrics.
        FontStrike strike = getStrike(font, (FontRenderContext) null);
        StrikeMetrics sm = strike.getFontMetrics();
        metrics[0] = sm.getAscent();
        metrics[1] = sm.getDescent();
        metrics[2] = sm.getLeading();
        metrics[3] = sm.getMaxAdvance();
        getStyleMetrics(font, metrics, 4);
    }

    /** Upstream signature is getStyleMetrics(float pointSize, float[], int);
     *  ours carries the Font because this Font2D is a SINGLETON over several
     *  faces (SfntlyFont2D resolves the face from the font's family/style,
     *  where upstream's TrueTypeFont IS the face). Default body VERBATIM
     *  upstream Font2D.getStyleMetrics. */
    public void getStyleMetrics(Font font, float[] metrics, int offset) {
        float pointSize = font.getSize2D();
        metrics[offset] = -metrics[0] / 2.5f;
        metrics[offset + 1] = pointSize / 12;
        metrics[offset + 2] = metrics[offset + 1] / 1.5f;
        metrics[offset + 3] = metrics[offset + 1];
    }

    /** VERBATIM upstream: fills ascent/descent/leading/maxAdvance from the
     *  frc-selected strike (no longer delegates to the 8-slot variant). */
    public void getFontMetrics(Font font, FontRenderContext frc,
                               float[] metrics) {
        StrikeMetrics strikeMetrics = getStrike(font, frc).getFontMetrics();
        metrics[0] = strikeMetrics.getAscent();
        metrics[1] = strikeMetrics.getDescent();
        metrics[2] = strikeMetrics.getLeading();
        metrics[3] = strikeMetrics.getMaxAdvance();
    }

    public boolean useAAForPtSize(int ptsize) {
        return true;
    }

    public String getPostscriptName() { return "Unknown"; }
    public String getFontName(java.util.Locale l) { return "Unknown"; }
    public String getFamilyName(java.util.Locale l) { return "Unknown"; }

    public int getStyle() { return 0; }
    public int getWidth() { return FWIDTH_NORMAL; }
    public int getWeight() { return FWEIGHT_NORMAL; }

    public int getNumGlyphs() { return 0; }
    public int getMissingGlyphCode() { return 0; }

    public int charToGlyph(int wchar) { return wchar; }
    public int charToVariationGlyph(int wchar, int vs) { return wchar; }
    public boolean canDisplay(char c) { return true; }
    public boolean canDisplay(int cp) { return true; }

    public byte getBaselineFor(char c) { return 0; }

    public float getItalicAngle(Font font, AffineTransform at,
                                Object aaHint, Object fmHint) {
        return 0f;
    }

    public boolean canDoStyle(int style) { return true; }
    public boolean hasSupplementaryChars() { return false; }
}
