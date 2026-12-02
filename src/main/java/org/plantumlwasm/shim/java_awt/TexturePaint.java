// PROVENANCE: home-grown shim (link-only) for java.awt.TexturePaint.
// Category: GLUE. Pulled by DriverRectangleG2d (background patterns/hatching)
// for LINKING only: no UPattern producer exists in the pinned 1.2026.6 jar
// (managePattern is the sole upstream TexturePaint constructor - verified by
// reference scan, tracker E6), so the raster path can never receive one.
// RasterGraphics2D fails LOUDLY on any unknown Paint; if an upstream bump
// wires a producer, port the JDK TexturePaintContext then.
package org.plantumlwasm.shim.java_awt;

import org.plantumlwasm.shim.java_awt_geom.Rectangle2D;

public class TexturePaint {
    private final java.awt.image.BufferedImage txtr;
    private final Rectangle2D anchor;

    public TexturePaint(java.awt.image.BufferedImage txtr, Rectangle2D anchor) {
        this.txtr = txtr;
        this.anchor = anchor;
    }

    public java.awt.image.BufferedImage getImage() { return txtr; }
    public Rectangle2D getAnchorRect() { return anchor; }

    public int getTransparency() { return 3 /*TRANSLUCENT*/; }
}
