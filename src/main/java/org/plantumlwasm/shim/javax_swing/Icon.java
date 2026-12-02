// PROVENANCE: linking shim (javax.swing OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * javax.swing.Icon interface: the central type of jlatexmath rendering
 * (TeXIcon implements Icon; LatexBuilder/ConverterSvg consume
 * paintIcon/getIconWidth/getIconHeight). Exact JDK signatures.
 */
package org.plantumlwasm.shim.javax_swing;

import org.plantumlwasm.shim.java_awt.Component;
import org.plantumlwasm.shim.java_awt.Graphics;

public interface Icon {
    void paintIcon(Component c, Graphics g, int x, int y);
    int getIconWidth();
    int getIconHeight();
}
