// PROVENANCE: home-grown shim (java.awt.PaintContext marker). Category: GLUE.
// Return type of Paint.createContext. Never instantiated/called on our
// raster path (RasterGraphics2D computes pixels by hand); serves ONLY so
// the GradientPaint shim can `implements java.awt.Paint` with the SAME
// method surface as the real java.awt.GradientPaint, so the vtable layout
// matches (otherwise the virtual dispatch from code compiled against the
// real JDK hits an out-of-bounds slot = wasm trap).
package org.plantumlwasm.shim.java_awt;

public interface PaintContext {
}
