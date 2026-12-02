// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.SunFontManager. FontDesignMetrics.getMetrics
 * references getInstance().usingAlternateCompositeFonts() to decide
 * whether to bypass the metrics cache - on our path the answer is always
 * false (we never register alternate fonts), so the cache path is used
 * and SunFontManager has no other duties.
 */
package org.plantumlwasm.shim.sun_font;

public final class SunFontManager {

    private static final SunFontManager INSTANCE = new SunFontManager();

    private SunFontManager() {}

    public static SunFontManager getInstance() {
        return INSTANCE;
    }

    public boolean usingAlternateCompositeFonts() {
        return false;
    }
}
