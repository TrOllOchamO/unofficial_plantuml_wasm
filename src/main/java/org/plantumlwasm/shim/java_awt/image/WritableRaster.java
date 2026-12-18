// PROVENANCE: linking shim (java.awt.image OpenJDK signature, minimal
// surface). Category: GLUE. Sole consumer: VP8Frame.useBufferedImage
// (per-pixel setPixel({r,g,b})); writes into the shim BufferedImage's int[]
// via setRGB (TYPE_INT_RGB semantics: opaque alpha, like the real raster).
package org.plantumlwasm.shim.java_awt.image;

public final class WritableRaster {

    private final BufferedImage owner;

    WritableRaster(BufferedImage owner) {
        this.owner = owner;
    }

    public void setPixel(int x, int y, int[] c) {
        owner.setRGB(x, y, (c[0] << 16) | (c[1] << 8) | c[2]);
    }

    /** getSample(x, y, band) : bande 0=R, 1=G, 2=B (DirectColorModel RGB). */
    public int getSample(int x, int y, int b) {
        return (owner.getRGB(x, y) >> (16 - 8 * b)) & 0xFF;
    }
}
