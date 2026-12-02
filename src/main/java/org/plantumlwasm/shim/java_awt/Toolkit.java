// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.Toolkit. FontMetrics static initializer calls
 * Toolkit.loadLibraries() - a no-op native library loader on our path.
 */
package org.plantumlwasm.shim.java_awt;

public abstract class Toolkit {
    public static void loadLibraries() {}
    public abstract int getScreenResolution();

    /** jlatexmath: TeXFormula.<clinit> (behind !isHeadless(), NEVER taken:
     *  our isHeadless()=true like the CLI's -Djava.awt.headless) and
     *  GraphicsAtom (\includegraphics, unexercisable under WASI). Link-only. */
    private static final Toolkit DEFAULT = new Toolkit() {
        @Override public int getScreenResolution() {
            throw new UnsupportedOperationException("headless");
        }
    };

    public static Toolkit getDefaultToolkit() {
        return DEFAULT;
    }

    public Image getImage(java.net.URL url) { return null; }

    public Image getImage(String filename) { return null; }
}
