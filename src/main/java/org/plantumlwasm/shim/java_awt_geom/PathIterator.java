// PROVENANCE: linking shim (java.awt.geom OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.java_awt_geom;

/**
 * Shim for java.awt.geom.PathIterator. Signatures match JDK exactly so
 * bytecode referencing the JDK type remaps transparently. Mapped via
 * {@code mapPackageHierarchy|org.plantumlwasm.shim.java_awt_geom=java.awt.geom}.
 */
public interface PathIterator {
    int WIND_EVEN_ODD = 0;
    int WIND_NON_ZERO = 1;
    int SEG_MOVETO = 0;
    int SEG_LINETO = 1;
    int SEG_QUADTO = 2;
    int SEG_CUBICTO = 3;
    int SEG_CLOSE = 4;

    int getWindingRule();
    boolean isDone();
    void next();
    int currentSegment(float[] coords);
    int currentSegment(double[] coords);
}
