// PROVENANCE: linking shim (javax.imageio OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.javax_imageio;

import org.plantumlwasm.shim.java_awt.image.RenderedImage;
import java.io.OutputStream;

/** Stub for javax.imageio.ImageIO. Never reached on our code path. */
public final class ImageIO {
    private ImageIO() {}
    public static boolean write(RenderedImage im, String format, OutputStream out) {
        return false;
    }
}
