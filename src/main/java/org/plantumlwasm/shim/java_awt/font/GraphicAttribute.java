// PROVENANCE: linking shim (OpenJDK21 java.awt signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.font.GraphicAttribute - only the four alignment
 * constants that CoreMetrics.effectiveBaselineOffset switches on. Upstream
 * is a full abstract class for embedding arbitrary graphics in styled
 * text; we never take that path.
 */
package org.plantumlwasm.shim.java_awt.font;

public abstract class GraphicAttribute {
    public static final int TOP_ALIGNMENT    = -1;
    public static final int BOTTOM_ALIGNMENT = -2;
    public static final int ROMAN_BASELINE   = 0;
    public static final int CENTER_BASELINE  = 1;
    public static final int HANGING_BASELINE = 2;

    private final int alignment;

    protected GraphicAttribute(int alignment) {
        this.alignment = alignment;
    }

    public final int getAlignment() { return alignment; }

    public abstract float getAscent();
    public abstract float getDescent();
    public abstract float getAdvance();
}
