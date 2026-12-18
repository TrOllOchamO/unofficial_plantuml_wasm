// PROVENANCE: linking shim (java.awt OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Link-only for jlatexmath GraphicsAtom (\includegraphics). Load tracking
 * is moot under WASI (images always resolved or null).
 */
package org.plantumlwasm.shim.java_awt;

public class MediaTracker {
    public MediaTracker(Component comp) {}
    public void addImage(Image image, int id) {}
    public void waitForID(int id) throws InterruptedException {}
    public void removeImage(Image image, int id) {}
}
