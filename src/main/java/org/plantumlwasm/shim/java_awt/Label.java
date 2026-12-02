// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Link-only for jlatexmath GraphicsAtom (\includegraphics: new Label() as
 * the MediaTracker observer). Path unexercisable under WASI (no image
 * files; Toolkit.getImage returns null).
 */
package org.plantumlwasm.shim.java_awt;

public class Label extends Component {
    public Label() {}
}
