// PROVENANCE: home-grown shim (java.awt.MultipleGradientPaint API, minimal
// surface). Category: GLUE. 1.2026.6: DriverRectangleG2d builds a
// LinearGradientPaint (multi-stop, HColorLinearGradient) - this class carries
// the CycleMethod enum and the shared data (same pattern as the GradientPaint
// shim: java.awt.Color handled by the classlib). The byte-exact raster
// rendering of multi-stop gradients is only ported if the PNG corpus
// exercises it (see RasterGraphics2D).
package org.plantumlwasm.shim.java_awt;

// implements java.awt.Paint (like the real java.awt.MultipleGradientPaint) so
// the shim's vtable matches the one expected by code compiled against the
// real JDK (otherwise out-of-bounds virtual dispatch = wasm trap; see
// GradientPaint).
public abstract class MultipleGradientPaint implements java.awt.Paint {

    public enum CycleMethod { NO_CYCLE, REFLECT, REPEAT }

    final float[] fractions;
    final java.awt.Color[] colors;
    final CycleMethod cycleMethod;

    MultipleGradientPaint(float[] fractions, java.awt.Color[] colors, CycleMethod cycleMethod) {
        // VERBATIM normalization of the java.awt.MultipleGradientPaint ctor
        // (openjdk/jdk25u@jdk-25.0.2-ga): if the first fraction != 0 or the
        // last != 1, a stop is INSERTED with the extreme color replicated.
        // The getters (hence the createContext routing + the render context)
        // see the normalized values, like on the CLI.
        boolean fixFirst = false;
        boolean fixLast = false;
        int len = fractions.length;
        int off = 0;
        if (fractions[0] != 0f) {
            fixFirst = true;
            len++;
            off++;
        }
        if (fractions[fractions.length - 1] != 1f) {
            fixLast = true;
            len++;
        }
        this.fractions = new float[len];
        System.arraycopy(fractions, 0, this.fractions, off, fractions.length);
        this.colors = new java.awt.Color[len];
        System.arraycopy(colors, 0, this.colors, off, colors.length);
        if (fixFirst) {
            this.fractions[0] = 0f;
            this.colors[0] = colors[0];
        }
        if (fixLast) {
            this.fractions[len - 1] = 1f;
            this.colors[len - 1] = colors[colors.length - 1];
        }
        this.cycleMethod = cycleMethod;
    }

    public final float[] getFractions() { return fractions.clone(); }
    public final java.awt.Color[] getColors() { return colors.clone(); }
    public final CycleMethod getCycleMethod() { return cycleMethod; }
    public int getTransparency() { return 3; /* TRANSLUCENT */ }

    // Required by java.awt.Paint (vtable alignment). Never called.
    public java.awt.PaintContext createContext(java.awt.image.ColorModel cm,
            java.awt.Rectangle deviceBounds, java.awt.geom.Rectangle2D userBounds,
            java.awt.geom.AffineTransform xform, java.awt.RenderingHints hints) {
        return null;
    }
}
