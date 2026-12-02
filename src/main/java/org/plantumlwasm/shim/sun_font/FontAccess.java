// PROVENANCE: linking shim (OpenJDK21 sun.font signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.font.FontAccess - normally a privileged-access
 * bridge between java.awt.Font (no direct sun.font.* references) and
 * the font manager. For our purposes it's just a way to map a Font
 * instance to its Font2D.
 *
 * Populated by com.example.plantuml.embed.SfntlyFont2D in its static
 * initializer.
 */
package org.plantumlwasm.shim.sun_font;

import org.plantumlwasm.shim.java_awt.Font;

public abstract class FontAccess {

    private static FontAccess access;

    public static void setFontAccess(FontAccess a) {
        access = a;
    }

    public static FontAccess getFontAccess() {
        return access;
    }

    public abstract Font2D getFont2D(Font font);

    public abstract void setFont2D(Font font, Font2DHandle handle);

    public abstract void setCreatedFont(Font font);
    public abstract boolean isCreatedFont(Font font);

    public abstract Font2DHandle getFont2DHandle(Font font);
}
