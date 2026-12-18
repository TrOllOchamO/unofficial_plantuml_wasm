// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/java/awt/Font.java sha256:466d7b6de95d8f4c [nodiff: parts ported]
// PROVENANCE: home-grown code (java.awt.Font shim): metrics routed to the OpenJDK21 FontDesignMetrics port (via FontDesignMetricsBridge / sun_font), backed by sfntly (FontMetricsEmbed). Category: GLUE.
/*
 * Shim of java.awt.Font.
 *
 * Reached at LINK time by UGraphicSvg / drivers and by
 * UFontImpl.getUnderlayingFont. Upstream measures text via
 * java.awt.Font.getStringBounds / getLineMetrics: we route them to the
 * OpenJDK21 FontDesignMetrics port (verbatim getSimpleBounds - sum of
 * fp-rounded per-character advances, WITHOUT kerning) via
 * FontDesignMetricsBridge. The raw TTF data (hmtx/head/hhea) still comes
 * from sfntly (FontMetricsEmbed, the embedded DejaVu faces); glyphs and
 * hinting go through FreeType (FreetypeBridge).
 *
 * Resolved in place of java.awt.Font via mapPackageHierarchy in
 * META-INF/teavm.properties.
 */
/*
 * Copyright (c) 1995, 2024, Oracle and/or its affiliates. All rights reserved.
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

import org.plantumlwasm.shim.java_awt.font.FontRenderContext;
import org.plantumlwasm.shim.java_awt.font.LineMetrics;
import org.plantumlwasm.shim.java_awt_geom.AffineTransform;
import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;
import org.plantumlwasm.shim.sun_font.FontDesignMetricsBridge;

public class Font {

    public static final int PLAIN  = 0;
    public static final int BOLD   = 1;
    public static final int ITALIC = 2;
    public static final int ROMAN_BASELINE = 0;
    public static final int CENTER_BASELINE = 1;
    public static final int HANGING_BASELINE = 2;

    public static final int LAYOUT_LEFT_TO_RIGHT = 0;
    public static final int LAYOUT_RIGHT_TO_LEFT = 1;
    public static final int LAYOUT_NO_START_CONTEXT = 2;
    public static final int LAYOUT_NO_LIMIT_CONTEXT = 4;

    public static final String DIALOG = "Dialog";
    public static final String DIALOG_INPUT = "DialogInput";
    public static final String SANS_SERIF = "SansSerif";
    public static final String SERIF = "Serif";
    public static final String MONOSPACED = "Monospaced";

    public static final int TRUETYPE_FONT = 0;
    public static final int TYPE1_FONT = 1;

    private final String name;
    private final int style;
    private final float pointSize;

    /** Epoch of the USER fonts (render-puml's `fonts` arg): bumped by
     *  FontMetricsEmbed.applyUserFonts when the face set changes. Captured at
     *  construction and included in equals/hashCode: FontDesignMetrics'
     *  metricsCache (an OpenJDK file, unmodified) is keyed by Font - without
     *  the epoch, two renders where the SAME family designates OTHER TTF
     *  bytes would reuse stale metrics. Stays 0 as long as the arg is never
     *  used (equals/hashCode unchanged on the standard path). */
    private static volatile int USER_FONT_EPOCH = 0;
    private final int userFontEpoch;

    public static void bumpUserFontEpoch() { USER_FONT_EPOCH++; }

    public Font(String name, int style, int size) {
        this(name, style, (float) size);
    }

    public Font(Font font) {
        this(font.name, font.style, font.pointSize);
    }

    private Font(String name, int style, float pointSize) {
        this.name = name == null ? DIALOG : name;
        this.style = style;
        this.pointSize = pointSize;
        this.userFontEpoch = USER_FONT_EPOCH;
    }

    public Font deriveFont(int style, float size) {
        return new Font(name, style, size);
    }

    public Font deriveFont(float size) { return deriveFont(style, size); }
    public Font deriveFont(int newStyle) { return deriveFont(newStyle, pointSize); }
    public Font deriveFont(AffineTransform trans) { return this; }

    // 1.2026.6: UFontFace.deriveFont passes bold/italic through attributes
    // (TextAttribute.WEIGHT/POSTURE) instead of the int style. JDK
    // semantics: WEIGHT >= WEIGHT_BOLD (2.0) => BOLD style, POSTURE != 0 =>
    // ITALIC. A no-op here would measure ALL bold text with the regular
    // metrics (byte-wrong metrics on every bold text).
    public Font deriveFont(java.util.Map<? extends java.text.AttributedCharacterIterator.Attribute, ?> attrs) {
        int newStyle = style;
        float newSize = pointSize;
        final Object w = attrs.get(org.plantumlwasm.shim.java_awt.font.TextAttribute.WEIGHT);
        if (w instanceof Number)
            newStyle = ((Number) w).floatValue() >= 2.0f ? (newStyle | BOLD) : (newStyle & ~BOLD);
        final Object p = attrs.get(org.plantumlwasm.shim.java_awt.font.TextAttribute.POSTURE);
        if (p instanceof Number)
            newStyle = ((Number) p).floatValue() != 0f ? (newStyle | ITALIC) : (newStyle & ~ITALIC);
        final Object s = attrs.get(org.plantumlwasm.shim.java_awt.font.TextAttribute.SIZE);
        if (s instanceof Number)
            newSize = ((Number) s).floatValue();
        return new Font(name, newStyle, newSize);
    }

    public java.util.Map<java.text.AttributedCharacterIterator.Attribute, Object> getAttributes() {
        return new java.util.HashMap<>();
    }

    public static Font decode(String str) { return new Font(str, PLAIN, 12); }

    /** JDK semantics: the returned Font is size 1, PLAIN style, family read
     *  from the TTF's `name` table. On the CLI the Font object CARRIES its
     *  face; our world resolves by NAME (resolve), so the face is installed
     *  into the permanent created-fonts registry right here (jlatexmath
     *  path: DefaultTeXFontParser.createFont, which registerFonts it
     *  afterwards). */
    public static Font createFont(int fontFormat, java.io.InputStream fontStream)
            throws java.io.IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = fontStream.read(chunk)) > 0) buf.write(chunk, 0, n);
        String family = org.plantumlwasm.shim.font.FontMetricsEmbed
                .registerCreatedFont(buf.toByteArray());
        if (family == null)
            throw new java.io.IOException("Font.createFont: fonte illisible");
        return new Font(family, PLAIN, 1);
    }
    public static Font createFont(int fontFormat, java.io.File fontFile) {
        throw new UnsupportedOperationException("Font.createFont(File) sous WASI");
    }

    public String getName()       { return name; }
    public String getFontName()   { return name; }
    public String getFontName(java.util.Locale l) { return name; }
    public String getFamily()     { return name; }
    public String getFamily(java.util.Locale l) { return name; }
    /** AWT semantics for the LOGICAL families: getPSName() of a logical font
     *  is "<CanonicalName>.<style>" (e.g. "SansSerif.plain"), printed by the
     *  EPS text driver after `findfont` (UFontImpl.getFamily, EPS context).
     *  Non-logical names keep the raw name (AWT would return the physical
     *  font's PostScript name; no byte-tested path reaches that case). */
    public String getPSName() {
        final String logical = logicalName();
        return logical != null ? logical + "." + styleSuffix() : name;
    }
    public String getPostscriptName() { return getPSName(); }

    private String logicalName() {
        if (name.equalsIgnoreCase("sansserif")) return SANS_SERIF;
        if (name.equalsIgnoreCase("serif")) return SERIF;
        if (name.equalsIgnoreCase("monospaced")) return MONOSPACED;
        if (name.equalsIgnoreCase("dialoginput")) return DIALOG_INPUT;
        if (name.equalsIgnoreCase("dialog")) return DIALOG;
        return null;
    }

    private String styleSuffix() {
        if (isBold() && isItalic()) return "bolditalic";
        if (isBold()) return "bold";
        if (isItalic()) return "italic";
        return "plain";
    }

    public int getStyle()         { return style; }
    public int getSize()          { return (int) pointSize; }
    public float getSize2D()      { return pointSize; }

    public boolean isPlain()      { return style == PLAIN; }
    public boolean isBold()       { return (style & BOLD) != 0; }
    public boolean isItalic()     { return (style & ITALIC) != 0; }

    public boolean isTransformed() { return false; }
    public AffineTransform getTransform() { return new AffineTransform(); }

    public boolean hasLayoutAttributes() { return false; }
    public boolean hasUniformLineMetrics() { return true; }

    public int canDisplayUpTo(String str) { return -1; }
    public int canDisplayUpTo(char[] text, int start, int limit) { return -1; }

    public int getNumGlyphs() { return 0; }
    public int getMissingGlyphCode() { return 0; }
    public byte getBaselineFor(char c) { return ROMAN_BASELINE; }

    public float getItalicAngle() { return 0f; }

    // --- Metrics: OpenJDK21 FontDesignMetrics port backed by sfntly. -------

    public LineMetrics getLineMetrics(String str, FontRenderContext frc) {
        return FontDesignMetricsBridge.lineMetrics(this, str, frc);
    }

    public LineMetrics getLineMetrics(String str, int beginIndex, int limit, FontRenderContext frc) {
        return getLineMetrics(str.substring(beginIndex, limit), frc);
    }

    public LineMetrics getLineMetrics(char[] chars, int beginIndex, int limit, FontRenderContext frc) {
        return getLineMetrics(new String(chars, beginIndex, limit - beginIndex), frc);
    }

    public LineMetrics getLineMetrics(java.text.CharacterIterator ci, int beginIndex, int limit, FontRenderContext frc) {
        StringBuilder sb = new StringBuilder();
        char c = ci.setIndex(beginIndex);
        for (int i = beginIndex; i < limit; i++) {
            sb.append(c);
            c = ci.next();
        }
        return getLineMetrics(sb.toString(), frc);
    }

    public Rectangle2D getStringBounds(String str, FontRenderContext frc) {
        return FontDesignMetricsBridge.stringBounds(this, str, frc);
    }

    /** ditaa FontMeasurer.getZHeight: the "Z" outline measured via
     *  getOutline().getBounds() - see FtGlyphVector (FreeType + verbatim
     *  GeneralPath). The FRC is ignored as in TextLayout (identity, aa/fm
     *  off). */
    public org.plantumlwasm.shim.java_awt.font.GlyphVector createGlyphVector(
            FontRenderContext frc, String str) {
        return new org.plantumlwasm.shim.java_awt.font.FtGlyphVector(this, str);
    }

    public Rectangle2D getStringBounds(String str, int beginIndex, int limit, FontRenderContext frc) {
        return getStringBounds(str.substring(beginIndex, limit), frc);
    }

    public Rectangle2D getStringBounds(char[] chars, int beginIndex, int limit, FontRenderContext frc) {
        return getStringBounds(new String(chars, beginIndex, limit - beginIndex), frc);
    }

    public Rectangle2D getStringBounds(java.text.CharacterIterator ci, int beginIndex, int limit, FontRenderContext frc) {
        StringBuilder sb = new StringBuilder();
        char c = ci.setIndex(beginIndex);
        for (int i = beginIndex; i < limit; i++) {
            sb.append(c);
            c = ci.next();
        }
        return getStringBounds(sb.toString(), frc);
    }

    /** VERBATIM java.awt.Font.getMaxCharBounds (openjdk/jdk25u@
     *  jdk-25.0.5-ga): metrics[0..3] = ascent/descent/leading/maxAdvance
     *  from Font2D.getFontMetrics (replaces the old 0.8/1.2 x pointSize
     *  heuristic). */
    public Rectangle2D getMaxCharBounds(FontRenderContext frc) {
        float[] metrics = new float[4];
        org.plantumlwasm.shim.sun_font.FontUtilities.getFont2D(this)
                .getFontMetrics(this, frc, metrics);
        return new Rectangle2D.Float(0, -metrics[0],
                                metrics[3],
                                metrics[0] + metrics[1] + metrics[2]);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Font)) return false;
        Font f = (Font) o;
        return f.style == style && f.pointSize == pointSize && f.name.equals(name)
                && f.userFontEpoch == userFontEpoch;
    }

    @Override
    public int hashCode() {
        return (name.hashCode() * 31 + style * 31 + Float.floatToIntBits(pointSize)) * 31
                + userFontEpoch;
    }
}
