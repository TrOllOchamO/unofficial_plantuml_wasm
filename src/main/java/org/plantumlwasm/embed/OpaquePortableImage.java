// PROVENANCE: our own code. Category: GLUE (runtime).
package org.plantumlwasm.embed;

import net.sourceforge.plantuml.klimt.awt.PortableImage;

/**
 * Delegating {@link PortableImage} marking an ALPHA-LESS raster. The CLI
 * decodes JPEG to an opaque {@code TYPE_3BYTE_BGR} image and the JDK
 * {@code PNGImageWriter} then emits color-type 2 (RGB); the interface does
 * not carry the color model, so SImageIO wraps its JPEG decodes in this
 * marker and {@code writePngJdk} picks the RGB leg on it.
 */
public final class OpaquePortableImage implements PortableImage {

    private final PortableImage delegate;

    public OpaquePortableImage(PortableImage delegate) {
        this.delegate = delegate;
    }

    /** The wrapped image, for callers mirroring the CLI legs that COPY into
     *  an alpha'd raster (ImageIcon file leg of AtomImg). */
    public PortableImage delegate() {
        return delegate;
    }

    @Override public int getWidth() { return delegate.getWidth(); }
    @Override public int getHeight() { return delegate.getHeight(); }
    @Override public int getRGB(int x, int y) { return delegate.getRGB(x, y); }
    @Override public void setRGB(int x, int y, int rgb) { delegate.setRGB(x, y, rgb); }
    @Override public java.awt.image.BufferedImage getBufferedImage() { return delegate.getBufferedImage(); }
    @Override public java.awt.Graphics2D createGraphics() { return delegate.createGraphics(); }
    @Override public java.awt.Graphics getGraphics() { return delegate.getGraphics(); }
    @Override public String toPngDataUrl() { return delegate.toPngDataUrl(); }
    @Override public int getTransparency() { return delegate.getTransparency(); }
    @Override public PortableImage getSubimage(int x, int y, int w, int h) { return delegate.getSubimage(x, y, w, h); }
    @Override public PortableImage scale(double factor, int hint) { return delegate.scale(factor, hint); }
}
