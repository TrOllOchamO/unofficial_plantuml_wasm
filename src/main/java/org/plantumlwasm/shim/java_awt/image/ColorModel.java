// PROVENANCE: linking shim (java.awt OpenJDK signature, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - slim java.awt.image.ColorModel for TeaVM-WASI. OpenPDF's
 * Image.getInstance(java.awt.Image) calls getColorModel().getNumColorComponents()
 * on every BufferedImage and tests `instanceof IndexColorModel`. We only ever
 * produce direct-colour images, so BufferedImage.getColorModel() returns this
 * plain (non-indexed) ColorModel; getNumColorComponents drives the RGB(=3)
 * colourspace choice. IndexColorModel extends this class purely so the dead
 * indexed branch links.
 */
package org.plantumlwasm.shim.java_awt.image;

public class ColorModel {

    private final int numColorComponents;

    public ColorModel(int numColorComponents) {
        this.numColorComponents = numColorComponents;
    }

    public int getNumColorComponents() {
        return numColorComponents;
    }
}
