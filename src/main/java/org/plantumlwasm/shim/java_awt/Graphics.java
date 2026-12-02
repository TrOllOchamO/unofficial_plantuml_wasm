// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for java.awt.Graphics. FontMetrics.getStringBounds(String,
 * Graphics) reads Graphics.getFont() / getFontRenderContext() - neither
 * fires on our path (upstream goes straight to Font.getStringBounds via
 * our StringBounderTeaVM). Exists for link compatibility.
 */
package org.plantumlwasm.shim.java_awt;

import org.plantumlwasm.shim.java_awt.font.FontRenderContext;

public abstract class Graphics {
    protected Graphics() {}

    public Font getFont() { return new Font(Font.DIALOG, Font.PLAIN, 12); }
    public FontMetrics getFontMetrics() { return getFontMetrics(getFont()); }
    public abstract FontMetrics getFontMetrics(Font f);

    /** XOR mode not ported: the only call site = ditaa BitmapRenderer under
     *  renderDebugLines(), a debug option NOT EXPOSED by PSystemDitaa
     *  (observed in the 1.2026.6 bytecode: only
     *  shadows/background/scale/separation/round are wired). Loud failure
     *  rather than silent divergence. */
    public void setXORMode(java.awt.Color c) {
        throw new UnsupportedOperationException("XOR paint mode");
    }

    public void setPaintMode() {
        throw new UnsupportedOperationException("setPaintMode");
    }
}
