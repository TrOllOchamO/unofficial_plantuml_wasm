// PROVENANCE: linking shim (java.awt OpenJDK signature, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - stub java.awt.image.IndexColorModel for TeaVM-WASI. DEAD path:
 * we only produce direct-colour images, so `getColorModel() instanceof
 * IndexColorModel` is always false and this class is never instantiated at
 * runtime. It exists (extending ColorModel) so the indexed branch of OpenPDF's
 * Image.getInstance links; every accessor throws (unreachable).
 */
package org.plantumlwasm.shim.java_awt.image;

public class IndexColorModel extends ColorModel {

    public IndexColorModel() {
        super(3);
    }

    public int getMapSize() {
        throw new UnsupportedOperationException();
    }

    public int getPixelSize() {
        throw new UnsupportedOperationException();
    }

    public int getTransparentPixel() {
        throw new UnsupportedOperationException();
    }

    public int getAlpha(int pixel) {
        throw new UnsupportedOperationException();
    }

    public void getReds(byte[] r) {
        throw new UnsupportedOperationException();
    }

    public void getGreens(byte[] g) {
        throw new UnsupportedOperationException();
    }

    public void getBlues(byte[] b) {
        throw new UnsupportedOperationException();
    }
}
