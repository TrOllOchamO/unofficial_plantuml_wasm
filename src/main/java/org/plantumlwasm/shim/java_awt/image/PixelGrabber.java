// PROVENANCE: linking shim (java.awt OpenJDK signature, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - slim java.awt.image.PixelGrabber for TeaVM-WASI. This is the
 * LIVE image-embed path: OpenPDF's Image.getInstance(java.awt.Image, ...) grabs
 * the ARGB pixels of the (direct-colour) BufferedImage via PixelGrabber, then
 * builds the PDF image XObject from them. We reproduce it by reading getRGB per
 * pixel (invocation on Image, never a checkcast to a shim FQN - MANIFEST
 * img-png-blit pitfall). Byte-parity holds because the pixels and OpenPDF's
 * downstream encoding are identical to the CLI's.
 */
package org.plantumlwasm.shim.java_awt.image;

import org.plantumlwasm.shim.java_awt.Image;

public class PixelGrabber {

    private final Image image;
    private final int x;
    private final int y;
    private final int w;
    private final int h;
    private final int[] pixels;

    public PixelGrabber(Image image, int x, int y, int w, int h, boolean forceRGB) {
        this.image = image;
        this.x = x;
        this.y = y;
        // w/h == -1 is the java.awt convention for "to the end of the image";
        // OpenPDF's getInstance(awtImage) always passes (0,0,-1,-1). Real
        // PixelGrabber resolves it from the producer; we read the dims directly.
        this.w = w >= 0 ? w : image.getWidth() - x;
        this.h = h >= 0 ? h : image.getHeight() - y;
        this.pixels = new int[this.w * this.h];
    }

    public boolean grabPixels() {
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++)
                pixels[j * w + i] = image.getRGB(x + i, y + j);
        return true;
    }

    /** ImageObserver.ALLBITS (0x20): static image fully available, no ABORT. */
    public int getStatus() {
        return 32;
    }

    public int getWidth() {
        return w;
    }

    public int getHeight() {
        return h;
    }

    public Object getPixels() {
        return pixels;
    }
}
