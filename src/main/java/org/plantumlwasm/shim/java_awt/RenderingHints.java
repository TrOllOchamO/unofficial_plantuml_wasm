// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.RenderingHints.
 *
 * FontRenderContext / FontDesignMetrics / Font.getLineMetrics only use a
 * handful of RenderingHints constants (KEY_TEXT_ANTIALIASING /
 * KEY_FRACTIONALMETRICS + their VALUE_…_DEFAULT/ON/OFF singletons) and
 * call Key.isCompatibleValue(Object). The real RenderingHints is 1358
 * LOC and pulls in sun.awt.SunHints (another large dependency) but none
 * of that math ever runs on our text-measurement path - under TeaVM we
 * always go through the "default hints, identity transform" branch.
 *
 * So this shim provides only the surface the text-metric code reads.
 * The constants are distinct-identity Objects so `==` comparisons in
 * FontRenderContext.isAntiAliased / usesFractionalMetrics behave exactly
 * as upstream does on a default FontRenderContext.
 */
package org.plantumlwasm.shim.java_awt;

import java.util.HashMap;
import java.util.Map;

public class RenderingHints extends HashMap<Object, Object> {

    // SHADOW DELTA : extend HashMap so we ARE a Map<Object,Object>, matching
    // OpenJDK's RenderingHints class hierarchy. Required because Batik
    // svggen's GraphicContext.setRenderingHints(Map) gets passed a
    // RenderingHints instance, and the call site iterates entrySet().

    public RenderingHints() {}

    public RenderingHints(Map<?, ?> init) {
        super();
        if (init != null) {
            for (Map.Entry<?, ?> e : init.entrySet()) {
                put(e.getKey(), e.getValue());
            }
        }
    }


    public static class Key {
        private final int privateKey;

        protected Key(int privateKey) {
            this.privateKey = privateKey;
        }

        public boolean isCompatibleValue(Object val) {
            return true;
        }

        public final int intKey() {
            return privateKey;
        }

        @Override
        public final int hashCode() {
            return System.identityHashCode(this);
        }

        @Override
        public final boolean equals(Object o) {
            return this == o;
        }
    }

    public static final Key KEY_TEXT_ANTIALIASING = new Key(1);
    public static final Key KEY_FRACTIONALMETRICS = new Key(2);
    public static final Key KEY_RENDERING = new Key(3);
    public static final Key KEY_ANTIALIASING = new Key(4);
    public static final Key KEY_INTERPOLATION = new Key(5);
    public static final Key KEY_COLOR_RENDERING = new Key(6);

    public static final Object VALUE_TEXT_ANTIALIAS_DEFAULT = "TEXT_ANTIALIAS_DEFAULT";
    public static final Object VALUE_TEXT_ANTIALIAS_ON = "TEXT_ANTIALIAS_ON";
    public static final Object VALUE_TEXT_ANTIALIAS_OFF = "TEXT_ANTIALIAS_OFF";
    public static final Object VALUE_TEXT_ANTIALIAS_GASP = "TEXT_ANTIALIAS_GASP";
    public static final Object VALUE_TEXT_ANTIALIAS_LCD_HRGB = "TEXT_ANTIALIAS_LCD_HRGB";
    public static final Object VALUE_TEXT_ANTIALIAS_LCD_HBGR = "TEXT_ANTIALIAS_LCD_HBGR";
    public static final Object VALUE_TEXT_ANTIALIAS_LCD_VRGB = "TEXT_ANTIALIAS_LCD_VRGB";
    public static final Object VALUE_TEXT_ANTIALIAS_LCD_VBGR = "TEXT_ANTIALIAS_LCD_VBGR";

    public static final Object VALUE_FRACTIONALMETRICS_DEFAULT = "FRACTIONALMETRICS_DEFAULT";
    public static final Object VALUE_FRACTIONALMETRICS_ON = "FRACTIONALMETRICS_ON";
    public static final Object VALUE_FRACTIONALMETRICS_OFF = "FRACTIONALMETRICS_OFF";

    public static final Object VALUE_RENDER_SPEED = "RENDER_SPEED";
    public static final Object VALUE_RENDER_QUALITY = "RENDER_QUALITY";
    public static final Object VALUE_RENDER_DEFAULT = "RENDER_DEFAULT";

    public static final Object VALUE_ANTIALIAS_ON = "ANTIALIAS_ON";
    public static final Object VALUE_ANTIALIAS_OFF = "ANTIALIAS_OFF";
    public static final Object VALUE_ANTIALIAS_DEFAULT = "ANTIALIAS_DEFAULT";

    public static final Object VALUE_INTERPOLATION_NEAREST_NEIGHBOR = "INTERPOLATION_NEAREST_NEIGHBOR";
    public static final Object VALUE_INTERPOLATION_BILINEAR = "INTERPOLATION_BILINEAR";
    public static final Object VALUE_INTERPOLATION_BICUBIC = "INTERPOLATION_BICUBIC";

    public static final Object VALUE_COLOR_RENDER_SPEED = "COLOR_RENDER_SPEED";
    public static final Object VALUE_COLOR_RENDER_QUALITY = "COLOR_RENDER_QUALITY";
    public static final Object VALUE_COLOR_RENDER_DEFAULT = "COLOR_RENDER_DEFAULT";
}
