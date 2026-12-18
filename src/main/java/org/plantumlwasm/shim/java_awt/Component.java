// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Empty base for java.awt.Component: serves as the type of the
 * MediaTracker(Component) and Icon.paintIcon(Component, ...) signatures on
 * the jlatexmath path (GraphicsAtom/TeXIcon). Never instantiated directly.
 */
package org.plantumlwasm.shim.java_awt;

public abstract class Component {
    protected Component() {}

    /** TeXIcon.paintIcon reads the observer's color when no foreground is
     *  set - never the case for us (TeXIconBuilder always sets setForeground)
     *  nor for the CLI (same code). Loud failure if reached. */
    public java.awt.Color getForeground() {
        throw new UnsupportedOperationException("Component.getForeground");
    }
}
