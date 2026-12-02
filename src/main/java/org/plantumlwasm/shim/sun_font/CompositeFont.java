// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Marker class - FontDesignMetrics only tests
 *   FontUtilities.getFont2D(font) instanceof CompositeFont
 * to decide whether to bypass the metrics cache. Our SfntlyFont2D is NOT
 * a CompositeFont, so the test is always false and the cache path runs.
 */
package org.plantumlwasm.shim.sun_font;

public abstract class CompositeFont extends Font2D {
}
