// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/FontUtilities.java sha256:94bfdaf862f5c1fe [nodiff: parts ported]
// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation) (adapted to FontMetricsEmbed v1.1 forStyle). Category: GLUE.
/*
 * Concrete FontStrike backed by sfntly via FontMetricsEmbed. Provides
 * FontDesignMetrics with:
 *   - StrikeMetrics (ascent / descent / leading / max-advance)
 *   - per-codepoint advance widths
 *
 * Per-(style,size) cache: OpenJDK's Font2D.getStrike runs a sophisticated
 * AffineTransform-keyed cache through StrikeCache + StrikeDisposer. We only
 * see a handful of point sizes / styles across a render, so a plain
 * ConcurrentHashMap keyed by (size,style) is enough.
 *
 * Style + family resolution: two families are embedded (DejaVu Sans and
 * DejaVu Sans Mono). The family name (from java.awt.Font.getName) plus the
 * bold/italic bits select the real face through
 * FontMetricsEmbed.resolve(family, style) (divergences #1 + #3, resolved).
 * The widths we sum here therefore come from the *right* face, so bold /
 * italic / monospace labels all get the correct advances.
 *
 * N.B. StrikeMetrics stores ascent as a *negative* ascentY per upstream
 * convention (top-left coordinates) - getAscent() returns -ascentY. Our
 * FontMetricsEmbed.ascent(size) is already the positive ascent, so we negate
 * it going into ascentY.
 */
/*
 * Copyright (c) 2008, 2025, Oracle and/or its affiliates. All rights reserved.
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

import org.plantumlwasm.shim.font.FontMetricsEmbed;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

public final class SfntlyFontStrike extends FontStrike {

    private static final Map<String, SfntlyFontStrike> CACHE = new ConcurrentHashMap<>();

    private final float size;
    private final int style;
    private final FontMetricsEmbed fontMetrics;
    private final StrikeMetrics metrics;
    // JDK strike metrics: fm OFF (INT metrics) => GRID-FITTED advances
    // (FileFontStrike.getGlyphAdvance routes to hinted getGlyphMetrics,
    // mono when aa off); fm ON => fractional linear advances. The plantuml
    // path always measures fm ON (FileFormat.gg) - unchanged; the ditaa
    // path (FontMeasurer, default FRC) measures fm OFF / aa OFF.
    private final boolean fractionalMetrics;
    private final boolean antiAliased;

    private SfntlyFontStrike(float size, int style, String family,
                             boolean fractionalMetrics, boolean antiAliased) {
        this.size = size;
        this.style = style;
        this.fractionalMetrics = fractionalMetrics;
        this.antiAliased = antiAliased;
        this.fontMetrics = FontMetricsEmbed.resolve(family, style);
        this.metrics = buildMetrics(this.fontMetrics, size);
        this.strikeMetrics = this.metrics;
    }

    static SfntlyFontStrike get(float size, int style, String family) {
        return get(size, style, family, true, false);
    }

    static SfntlyFontStrike get(float size, int style, String family,
                                boolean fractionalMetrics, boolean antiAliased) {
        // Three embedded families (Sans / Mono / Serif); collapse to a single
        // family bit in the cache key so all proportional families share one
        // strike, all monospace families another, all serif families a third
        // (divergences #3 + #6). Mirror resolveVariant's order: mono first,
        // then serif, else sans. 'M'=mono, 'R'=seRif, 'S'=sans.
        // USER family (render-puml's `fonts` arg): EXACT key - the S/M/R
        // collapse would merge the user family with a built-in one (the
        // first constructed strike would win for all of them).
        final String famKey;
        if (FontMetricsEmbed.hasUserFamily(family)) {
            famKey = "U|" + family.toLowerCase(java.util.Locale.ROOT);
        } else if (FontMetricsEmbed.hasCreatedFamily(family)) {
            // CREATED family (Font.createFont, jlatexmath TeX TTF): exact
            // key, same reason as user families (the S/M/R collapse would
            // merge cmmi10 with SansSerif).
            famKey = "C|" + family.toLowerCase(java.util.Locale.ROOT);
        } else if (FontMetricsEmbed.isNotoEmojiFamily(family)) {
            // Noto Emoji is neither mono, serif, nor user: without this
            // branch it fell into the 'S' (sans-serif) bucket and COLLIDED
            // with SansSerif - the first constructed strike won for both
            // families (multi-font measurement bug revealed by Noto Emoji's
            // wide space, see creole-021). Distinct key 'E'.
            famKey = "E";
        } else {
            famKey = String.valueOf(FontMetricsEmbed.isMonoFamily(family) ? 'M'
                    : (FontMetricsEmbed.isSerifFamily(family) ? 'R' : 'S'));
        }
        String key = Float.floatToIntBits(size) + "|" + (style & 0xF) + "|" + famKey
                + "|" + (fractionalMetrics ? 'F' : 'I') + (antiAliased ? 'A' : 'B');
        SfntlyFontStrike s = CACHE.get(key);
        if (s == null) {
            s = new SfntlyFontStrike(size, style, family, fractionalMetrics, antiAliased);
            CACHE.put(key, s);
        }
        return s;
    }

    /** Clears the strike cache - called by FontMetricsEmbed.applyUserFonts
     *  when the user font set CHANGES (strikes built on the old set would be
     *  stale; the built-in strikes rebuild identically). Never called as
     *  long as the `fonts` arg is not used. */
    public static void clearCache() {
        CACHE.clear();
    }

    @Override
    public float getCodePointAdvance(int cp) {
        // FontMetricsEmbed.width applies kern pair adjustments at the
        // string level - for a single codepoint there is no kern neighbour,
        // so this returns the plain scaled hmtx advance. This matches how
        // OpenJDK's FontDesignMetrics.handleCharWidth / getLatinCharWidth
        // sum per-char advances WITHOUT kerning.
        //
        // sun.font.FontUtilities.isIgnorableWhitespace (openjdk/jdk25u@
        // jdk-25.0.5-ga): TrueTypeGlyphMapper.getGlyphFromCMAP maps these
        // codepoints onto INVISIBLE_GLYPH_ID BEFORE the cmap lookup ->
        // advance 0 whatever the font (rule widened in JDK 25; jdk-21 only
        // covered 09/0A/0D in CMap.getControlCodeGlyph - the reference
        // runtime is the container's JDK 25, probe-verified: gid=65535 for
        // each). 0B/0C/85/2028/2029 were missing: the json-012 "a\fb" box
        // was 8px too wide on the wasm side (.notdef advance counted for
        // U+000C).
        if (isIgnorableWhitespace(cp) || org.plantumlwasm.raster.RasterGraphics2D.isDefaultIgnorable(cp)) {
            return 0;
        }
        // fm OFF (INT metrics): the scaler's GRID-FITTED advance, like
        // FileFontStrike.getGlyphAdvance -> getGlyphMetrics (hinting v35,
        // TARGET_MONO when aa off, TARGET_NORMAL when aa on). 26.6 -> float.
        if (!fractionalMetrics) {
            final int gid = fontMetrics.glyphId(cp);
            if (gid > 0) {
                final int adv = org.plantumlwasm.bridge.FreetypeBridge.ftGetHintedAdvance26_6(
                        fontMetrics.ftSlot(), gid, size, antiAliased ? 0 : 1);
                if (adv >= 0) return adv / 64f;
            }
        }
        char[] ch = Character.toChars(cp);
        return (float) fontMetrics.width(new String(ch), size);
    }

    @Override
    public StrikeMetrics getFontMetrics() {
        return metrics;
    }

    // VERBATIM sun.font.FontUtilities.isIgnorableWhitespace
    // (openjdk/jdk25u@jdk-25.0.5-ga FontUtilities.java).
    private static boolean isIgnorableWhitespace(int ch) {
        return (ch >= 0x0009 && ch <= 0x000d)
            || ch == 0x0085
            || ch == 0x2028
            || ch == 0x2029;
    }

    private static StrikeMetrics buildMetrics(FontMetricsEmbed m, float size) {
        float ascent  = (float) m.ascent(size);
        float descent = (float) m.descent(size);
        float leading = (float) m.leading(size);  // hhea.lineGap (0 for DejaVu)
        // VERBATIM CLI chain (freetypeScaler getFontMetricsNative +
        // FreeType ft_recompute_scaled_metrics): PIX_ROUND(MulFix(
        // hhea.advanceWidthMax, x_scale)) / 64f. Replaces the old
        // `size` heuristic cap (only consumer: Font.getMaxCharBounds).
        float maxAdvance = m.maxAdvance(size);
        // ax=0, ay=-ascent, dx=0, dy=descent, bx=0, by=0, lx=0, ly=leading, mx=maxAdv, my=0
        return new StrikeMetrics(0f, -ascent, 0f, descent, 0f, 0f, 0f, leading,
                                 maxAdvance, 0f);
    }
}
