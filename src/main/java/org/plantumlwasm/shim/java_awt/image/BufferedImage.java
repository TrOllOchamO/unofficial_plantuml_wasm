// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - slim java.awt.image.BufferedImage for TeaVM-WASI: pure
 * int[] ARGB raster, WITHOUT ColorModel/Raster/GraphicsEnvironment.
 * Surface = what the wasm pipeline actually consumes:
 *   - PortableImageTeaVM.getBufferedImage() (raster <img:> embed path) and
 *     the zxing QR: ctor (w,h,type) + setRGB/getRGB;
 *   - RasterGraphics2D.drawImage: getWidth/getHeight/getRGB (SrcOver blit).
 * The JDK types (TYPE_INT_RGB/ARGB) do not change the storage: everything
 * is ARGB int; TYPE_INT_RGB merely forces opaque alpha on write, as the
 * real BufferedImage does.
 */
package org.plantumlwasm.shim.java_awt.image;

import org.plantumlwasm.shim.java_awt.Image;

/* implements RenderedImage like the real BufferedImage: ditaa
 * BitmapRenderer.renderToImage DECLARES it returns RenderedImage and then
 * PSystemDitaa re-checkcasts to BufferedImage. Without the interface link,
 * TeaVM's type inference under optimizationLevel=FULL concludes the flow is
 * impossible and devirtualizes build(BufferedImage) to an EMPTY table
 * (release-only `undefined element` trap; SIMPLE does not devirtualize). */
public class BufferedImage extends Image implements RenderedImage {

    public static final int TYPE_INT_RGB = 1;
    public static final int TYPE_INT_ARGB = 2;

    private final int width;
    private final int height;
    private final int type;
    private final int[] pixels;

    public BufferedImage(int width, int height, int imageType) {
        this.width = width;
        this.height = height;
        this.type = imageType;
        this.pixels = new int[width * height];
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getType() { return type; }

    public int getRGB(int x, int y) {
        return pixels[y * width + x];
    }

    public void setRGB(int x, int y, int rgb) {
        pixels[y * width + x] = (type == TYPE_INT_RGB) ? (rgb | 0xFF000000) : rgb;
    }

    /** VP8Frame.useBufferedImage writes via getWritableTile(0,0).setPixel:
     *  single-tile INT_RGB raster; setPixel({r,g,b}) routes to setRGB
     *  (opaque alpha forced for TYPE_INT_RGB, like the real raster). */
    public WritableRaster getWritableTile(int tileX, int tileY) {
        return new WritableRaster(this);
    }

    /** RasterGraphics2D over OUR pixels, through the PortableImage view
     *  below - hot path of ditaa (BitmapRenderer paints into a BufferedImage)
     *  and of FontMeasurer (offscreen FRC/FontMetrics). History: returned
     *  null (degraded contract, MANIFEST png-awt-shims, DriverShadowedG2d
     *  shadow omitted via swallowed NPE); the offscreen shadow now takes this
     *  real path, and ConvolveOp is the real MlibConvMxN port (shadow blur
     *  byte-identical since 0767f1b - the old "identity, no blur" note was
     *  stale). */
    public java.awt.Graphics2D createGraphics() {
        return new org.plantumlwasm.raster.RasterGraphics2D(new PortableView());
    }

    /** JDK contract: BufferedImage.getGraphics() == createGraphics(). */
    public java.awt.Graphics getGraphics() {
        return createGraphics();
    }

    /** PortableImage view (the upstream interface RasterGraphics2D consumes)
     *  over THIS BufferedImage's pixels. Semantics aligned on
     *  PortableImageTeaVM: bounded access, TYPE_INT_RGB forces alpha FF on
     *  read AND write (the JDK's alpha-less DirectColorModel). The 8 other
     *  members are never reached by RasterGraphics2D (grep:
     *  target.{getWidth,getHeight,getRGB,setRGB} only) - loud failure. */
    private final class PortableView implements net.sourceforge.plantuml.klimt.awt.PortableImage {
        public int getWidth() { return width; }
        public int getHeight() { return height; }
        public int getRGB(int x, int y) {
            if (x < 0 || x >= width || y < 0 || y >= height) return 0;
            final int p = pixels[y * width + x];
            return type == TYPE_INT_RGB ? (0xFF000000 | p) : p;
        }
        public void setRGB(int x, int y, int rgb) {
            if (x < 0 || x >= width || y < 0 || y >= height) return;
            pixels[y * width + x] = type == TYPE_INT_RGB ? (0xFF000000 | rgb) : rgb;
        }
        public java.awt.image.BufferedImage getBufferedImage() { throw new UnsupportedOperationException(); }
        public java.awt.Graphics2D createGraphics() { throw new UnsupportedOperationException(); }
        public java.awt.Graphics getGraphics() { throw new UnsupportedOperationException(); }
        public String toPngDataUrl() { throw new UnsupportedOperationException(); }
        public int getTransparency() { return type == TYPE_INT_RGB ? 1 : 3; }
        public net.sourceforge.plantuml.klimt.awt.PortableImage getSubimage(int x, int y, int w, int h) {
            throw new UnsupportedOperationException();
        }
        public net.sourceforge.plantuml.klimt.awt.PortableImage scale(double factor, int hint) {
            throw new UnsupportedOperationException();
        }
    }

    /** OpenPDF's Image.getInstance(java.awt.Image) reads getColorModel() (then
     *  getNumColorComponents()) BEFORE branching on IndexColorModel. Our images
     *  are always direct RGB(A), so we return a plain (non-indexed) ColorModel
     *  with 3 colour components (getNumColorComponents excludes alpha, like the
     *  real DirectColorModel). The direct branch then falls through to
     *  PixelGrabber, which is the live path. */
    public ColorModel getColorModel() {
        return new ColorModel(3);
    }

    /** getRaster() is only reached in the INDEXED branch (dead: we are direct
     *  colour), kept solely so the branch links. */
    public WritableRaster getRaster() {
        throw new UnsupportedOperationException();
    }
}
