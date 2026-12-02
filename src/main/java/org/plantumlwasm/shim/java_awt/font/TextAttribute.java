// PROVENANCE: linking shim (OpenJDK21 java.awt signatures, our implementation). Category: GLUE.
/*
 * Stub for java.awt.font.TextAttribute. Batik svggen / SVGFont introspects
 * AttributedString attributes - under TeaVM-WASI we don't drive that
 * code path (JLM uses Font.deriveFont without an attribute map), so the
 * type needs to link with key constants present but bodies stubbed.
 *
 * Added 2026-05-11. Public surface trimmed to what Batik/JLM bytecode
 * references (verified via `javap -c`).
 */
package org.plantumlwasm.shim.java_awt.font;

import java.text.AttributedCharacterIterator;

public final class TextAttribute extends AttributedCharacterIterator.Attribute {

    protected TextAttribute(String name) {
        super(name);
    }

    public static final TextAttribute FAMILY        = new TextAttribute("family");
    public static final TextAttribute WEIGHT        = new TextAttribute("weight");
    public static final TextAttribute WIDTH         = new TextAttribute("width");
    public static final TextAttribute POSTURE       = new TextAttribute("posture");
    public static final TextAttribute SIZE          = new TextAttribute("size");
    public static final TextAttribute TRANSFORM     = new TextAttribute("transform");
    public static final TextAttribute SUPERSCRIPT   = new TextAttribute("superscript");
    public static final TextAttribute FONT          = new TextAttribute("font");
    public static final TextAttribute CHAR_REPLACEMENT = new TextAttribute("char_replacement");
    public static final TextAttribute FOREGROUND    = new TextAttribute("foreground");
    public static final TextAttribute BACKGROUND    = new TextAttribute("background");
    public static final TextAttribute UNDERLINE     = new TextAttribute("underline");
    public static final TextAttribute STRIKETHROUGH = new TextAttribute("strikethrough");
    public static final TextAttribute RUN_DIRECTION = new TextAttribute("run_direction");
    public static final TextAttribute BIDI_EMBEDDING = new TextAttribute("bidi_embedding");
    public static final TextAttribute JUSTIFICATION = new TextAttribute("justification");
    public static final TextAttribute INPUT_METHOD_HIGHLIGHT = new TextAttribute("input_method_highlight");
    public static final TextAttribute INPUT_METHOD_UNDERLINE = new TextAttribute("input_method_underline");
    public static final TextAttribute SWAP_COLORS   = new TextAttribute("swap_colors");
    public static final TextAttribute NUMERIC_SHAPING = new TextAttribute("numeric_shaping");
    public static final TextAttribute KERNING       = new TextAttribute("kerning");
    public static final TextAttribute LIGATURES     = new TextAttribute("ligatures");
    public static final TextAttribute TRACKING      = new TextAttribute("tracking");

    // SHADOW DELTA : weight constants match OpenJDK Float values verbatim -
    // Batik svggen's SVGFont.weightToSVG does identity-hash comparisons
    // against these singletons, so Integer != Float matters.
    public static final Float WEIGHT_EXTRA_LIGHT = Float.valueOf(0.5f);
    public static final Float WEIGHT_LIGHT       = Float.valueOf(0.75f);
    public static final Float WEIGHT_DEMILIGHT   = Float.valueOf(0.875f);
    public static final Float WEIGHT_REGULAR     = Float.valueOf(1.0f);
    public static final Float WEIGHT_SEMIBOLD    = Float.valueOf(1.25f);
    public static final Float WEIGHT_MEDIUM      = Float.valueOf(1.5f);
    public static final Float WEIGHT_DEMIBOLD    = Float.valueOf(1.75f);
    public static final Float WEIGHT_BOLD        = Float.valueOf(2.0f);
    public static final Float WEIGHT_HEAVY       = Float.valueOf(2.25f);
    public static final Float WEIGHT_EXTRABOLD   = Float.valueOf(2.5f);
    public static final Float WEIGHT_ULTRABOLD   = Float.valueOf(2.75f);
    public static final Float POSTURE_REGULAR    = Float.valueOf(0.0f);
    public static final Float POSTURE_OBLIQUE    = Float.valueOf(0.20f);
    public static final Integer UNDERLINE_ON   = 0;
    public static final Boolean SWAP_COLORS_ON = Boolean.TRUE;
    public static final Boolean STRIKETHROUGH_ON = Boolean.TRUE;
    public static final Integer LIGATURES_ON   = 1;
    public static final Integer KERNING_ON     = 1;
    public static final Integer SUPERSCRIPT_SUPER = 1;
    public static final Integer SUPERSCRIPT_SUB  = -1;
}
