// PROVENANCE: our own code. Category: GLUE (runtime).
//
// Serves OpenPDF's bundled resources that BaseFont.getResourceStream would
// otherwise load with Class.getResourceAsStream, a no-op under TeaVM-WASI. For
// now only the standard-14 AFM (org/openpdf/text/pdf/fonts/*.afm), embedded by
// AfmDataGenerator; the PatchPdfAfm shadow inserts an early return here at the
// top of BaseFont.getResourceStream so font loading finds them.
package org.plantumlwasm.runtime;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import org.plantumlwasm.embed.AfmData;

public final class PdfResources {

    private PdfResources() {}

    /** Embedded stream for a bundled OpenPDF resource path, or null to let the
     *  original getResourceStream body run (returns null under WASI anyway). */
    public static InputStream getResourceStream(String name) {
        final byte[] b = AfmData.get(name);
        return b == null ? null : new ByteArrayInputStream(b);
    }
}
