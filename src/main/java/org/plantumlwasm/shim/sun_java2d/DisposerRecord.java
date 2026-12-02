// PROVENANCE: linking shim (OpenJDK21 sun.java2d signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.java2d.DisposerRecord.
 * See Disposer.java - resource-finalization interface, never invoked on
 * our path.
 */
package org.plantumlwasm.shim.sun_java2d;

public interface DisposerRecord {
    void dispose();
}
