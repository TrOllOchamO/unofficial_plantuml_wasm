// PROVENANCE: reused verbatim from src/main/java/com/example/plantuml/embed/EmbeddedDataUrlImage.java,
// renamed org.plantumlwasm.embed.EmbeddedDataUrlImage. Category: GLUE (embed).
/*
 * Minimal PortableImage wrapper for a raster already pre-encoded as
 * `data:image/png;base64,...`. The only PortableImage use on the
 * renderer's SVG path is:
 *
 *   DriverImagePng.draw -> SvgGraphics.svgImage -> toBase64(PortableImage)
 *                       -> SImageIO.write(image, "png", os) -> Base64Coder.encode
 *
 * and the final write `<image width=W height=H xlink:href="data:image/png;
 * base64,...">`. Our SImageIO.write shadow detects this subclass and emits
 * the original PNG bytes VERBATIM (decodes the dataUrl's base64, writes the
 * raw bytes) - hence byte identity vs the JAR reference that provided the
 * SAME bytes. No decode->re-encode round-trip, so PNG-encoder divergences
 * (zlib/filters) never arise.
 *
 * getWidth/getHeight/toPngDataUrl are functional; the (verbatim) SVG path
 * uses ONLY those. getRGB(x,y) is now functional for the EPS path
 * (DriverImageEps -> EpsGraphics.drawImage reads pixels one by one to emit
 * the PostScript `colorimage` operator): we LAZILY decode the embedded PNG
 * (base64 -> bytes -> SImageIO.decode) the first time a pixel is requested,
 * and serve getRGB from the decoded image. The SVG stays byte-identical (it
 * never touches getRGB; it emits the base64 verbatim via toPngDataUrl).
 * setRGB/getBufferedImage/createGraphics remain unsupported (AWT-raster
 * paths not reached). scale() returns self (PixelImage at scale==1 returns
 * the image as-is; EPS embeds at scale 1.0).
 */
package org.plantumlwasm.embed;

import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import net.sourceforge.plantuml.klimt.awt.PortableImage;

public final class EmbeddedDataUrlImage implements PortableImage {

    private static final String PNG_BASE64_PREFIX = "data:image/png;base64,";

    private final int width;
    private final int height;
    private final String dataUrl;

    /** Image decoded on demand (EPS getRGB path). Null while no pixel has
     *  been requested - the SVG path NEVER triggers this decode. */
    private PortableImage decoded;

    public EmbeddedDataUrlImage(int width, int height, String dataUrl) {
        this.width = width;
        this.height = height;
        this.dataUrl = dataUrl;
    }

    /** Decodes (once) the embedded base64 PNG into a PortableImage with
     *  live pixels, to serve getRGB on the EPS path. */
    private PortableImage decode() {
        if (decoded == null) {
            try {
                final String b64 = dataUrl.startsWith(PNG_BASE64_PREFIX)
                        ? dataUrl.substring(PNG_BASE64_PREFIX.length())
                        : dataUrl;
                final byte[] bytes = net.sourceforge.plantuml.utils.Base64Coder.decode(b64);
                decoded = net.sourceforge.plantuml.security.SImageIO.read(bytes);
            } catch (Exception e) {
                throw new UnsupportedOperationException(
                        "EmbeddedDataUrlImage.decode: " + e, e);
            }
        }
        return decoded;
    }

    @Override
    public int getWidth() {
        return width;
    }

    @Override
    public int getHeight() {
        return height;
    }

    @Override
    public String toPngDataUrl() {
        return dataUrl;
    }

    @Override
    public int getTransparency() {
        return 1;
    }

    @Override
    public PortableImage scale(double scaleFactor, int interpolationType) {
        return this;
    }

    @Override
    public PortableImage getSubimage(int x, int y, int w, int h) {
        throw new UnsupportedOperationException("EmbeddedDataUrlImage.getSubimage");
    }

    @Override
    public int getRGB(int x, int y) {
        return decode().getRGB(x, y);
    }

    @Override
    public void setRGB(int x, int y, int rgb) {
        throw new UnsupportedOperationException("EmbeddedDataUrlImage.setRGB");
    }

    @Override
    public BufferedImage getBufferedImage() {
        // <img:> embed path under PNG: DriverImageG2d draws the pixels.
        // Same lazy decode as getRGB (EPS) - SImageIO.read produces a
        // PortableImageTeaVM whose getBufferedImage copies the int[] into the
        // shim BufferedImage, blitted by RasterGraphics2D.drawImage.
        return decode().getBufferedImage();
    }

    @Override
    public Graphics2D createGraphics() {
        throw new UnsupportedOperationException("EmbeddedDataUrlImage.createGraphics");
    }

    @Override
    public Graphics getGraphics() {
        throw new UnsupportedOperationException("EmbeddedDataUrlImage.getGraphics");
    }
}
