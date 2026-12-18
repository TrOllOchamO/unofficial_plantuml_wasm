// PROVENANCE: home-grown shim (link-only) for java.awt.image.Kernel.
// Category: GLUE. Pulled ONLY by the PNG raster path
// (DriverShadowedG2d.getConvolveOp builds a shadow-blur kernel).
// The blur is REAL: BufferedImage.createGraphics() returns a
// RasterGraphics2D and ConvolveOp.filter runs the verbatim MlibConvMxN port,
// reading this kernel's data.
// Kept off the SVG path.
package org.plantumlwasm.shim.java_awt.image;

public class Kernel {
    private final int width;
    private final int height;
    private final float[] data;

    public Kernel(int width, int height, float[] data) {
        this.width = width;
        this.height = height;
        this.data = data;
    }

    public final int getWidth() { return width; }
    public final int getHeight() { return height; }
    public final int getXOrigin() { return (width - 1) >> 1; }
    public final int getYOrigin() { return (height - 1) >> 1; }
    public final float[] getKernelData(float[] dst) {
        if (dst == null) dst = new float[data.length];
        System.arraycopy(data, 0, dst, 0, data.length);
        return dst;
    }
}
