// PROVENANCE: linking shim (java.awt OpenJDK signature, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - stub java.awt.color.ICC_Profile for TeaVM-WASI. DEAD: OpenPDF's
 * Image keeps an ICC_Profile field, null for the direct-colour BufferedImages we
 * embed, and never applies it on that path. Present only as a type so the field
 * and the (unreachable) ICC accessors link.
 */
package org.plantumlwasm.shim.java_awt.color;

public class ICC_Profile {

    public byte[] getData() {
        throw new UnsupportedOperationException();
    }

    public int getNumComponents() {
        throw new UnsupportedOperationException();
    }
}
