// PROVENANCE: linking shim (OpenJDK21 java.awt signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.GraphicsEnvironment.
 *
 * FontDesignMetrics calls GraphicsEnvironment.isHeadless() once to decide
 * whether to look up a default FontRenderContext from the screen config.
 * Under TeaVM/WASI we are always headless; the lookup never fires.
 */
package org.plantumlwasm.shim.java_awt;

public abstract class GraphicsEnvironment {

    public static boolean isHeadless() {
        return true;
    }

    // env-info (`listfonts`, PSystemListFonts): called to enumerate the
    // available families. Under WASI we return the families ACTUALLY
    // embedded in THIS wasm (feature.fonts.* axes) - exactly the
    // environment information the env-info family must show (outside the
    // byte scope: the CLI will list the host JVM's fonts).
    public static GraphicsEnvironment getLocalGraphicsEnvironment() {
        return new GraphicsEnvironment() {
            @Override public Object getDefaultScreenDevice() {
                throw new UnsupportedOperationException("no screen under TeaVM/WASI");
            }
        };
    }

    /** CLI parity of the jlatexmath path (DefaultTeXFontParser.createFont):
     *  on the CLI, registerFont installs the created font into the JVM
     *  universe and returns true (unique TeX families). In our world the
     *  installation already happened in Font.createFont (created-fonts
     *  registry). */
    public boolean registerFont(java.awt.Font font) {
        return true;
    }

    public String[] getAvailableFontFamilyNames() {
        // Embedded PHYSICAL fonts (feature.fonts.* axes), the fonts of the
        // `fonts` argument (the CLI lists a registered font with the
        // installed ones) and the 5 Java LOGICAL families
        // (Dialog/DialogInput/Monospaced/SansSerif/Serif), which the JDK
        // ALWAYS enumerates (SunFontManager.getInstalledFontFamilyNames adds
        // the logical ones) and which also exist in our world (mapped to
        // DejaVu by FontMetricsEmbed.resolve, like the jdk-fontconfig pin on
        // the CLI side). Sorted as the JDK sorts them: a TreeMap keyed by
        // the lower-cased name (SunGraphicsEnvironment
        // .getAvailableFontFamilyNames), so listfonts (env-info-002) shows
        // the SAME list as the pinned reference CLI.
        final java.util.Locale locale = java.util.Locale.getDefault();
        final java.util.TreeMap<String, String> f = new java.util.TreeMap<>();
        java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of(
                "Dialog", "DialogInput", "Monospaced", "SansSerif", "Serif"));
        if (org.plantumlwasm.config.BuildConfig.FONT_SANS)  names.add("DejaVu Sans");
        if (org.plantumlwasm.config.BuildConfig.FONT_MONO)  names.add("DejaVu Sans Mono");
        if (org.plantumlwasm.config.BuildConfig.FONT_SERIF) names.add("DejaVu Serif");
        if (org.plantumlwasm.config.BuildConfig.FONT_NOTO_EMOJI) names.add("Noto Emoji");
        names.addAll(org.plantumlwasm.shim.font.FontMetricsEmbed.userFamilyNames());
        for (String n : names) f.putIfAbsent(n.toLowerCase(locale), n);
        return f.values().toArray(new String[0]);
    }

    public abstract Object getDefaultScreenDevice();
}
