// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - slim java.awt.Image for TeaVM-WASI. Empty abstract base:
 * serves as the type of the Graphics.drawImage(Image, ...) signatures and
 * as the parent of our BufferedImage shim. No JDK member is required by the
 * pipeline (the blit goes through BufferedImage.getRGB).
 */
package org.plantumlwasm.shim.java_awt;

public abstract class Image {
    protected Image() {
    }

    /** Not on real java.awt.Image; lets our PixelGrabber shim read pixels by
     *  invocation (BufferedImage overrides it) instead of a checkcast to a
     *  shim FQN, which TeaVM does not remap (MANIFEST img-png-blit pitfall). */
    public int getRGB(int x, int y) {
        throw new UnsupportedOperationException();
    }

    /** Same invocation-not-checkcast reason: our PixelGrabber resolves the
     *  w=h=-1 ("whole image") convention via these (BufferedImage overrides). */
    public int getWidth() {
        throw new UnsupportedOperationException();
    }

    public int getHeight() {
        throw new UnsupportedOperationException();
    }

    /** JDK signatures (observer ignored: our images are always complete in
     *  memory, like a real BufferedImage) - reached by ditaa BitmapRenderer
     *  (centering of custom-shape images). */
    public int getWidth(java.awt.image.ImageObserver observer) {
        return getWidth();
    }

    public int getHeight(java.awt.image.ImageObserver observer) {
        return getHeight();
    }
}
