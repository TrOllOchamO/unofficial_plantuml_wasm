// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.javax_xml.transform.stream;

import org.plantumlwasm.shim.javax_xml.transform.Result;
import java.io.OutputStream;

public class StreamResult implements Result {
    private final OutputStream outputStream;
    public StreamResult(OutputStream os) { this.outputStream = os; }
    public OutputStream getOutputStream() { return outputStream; }
}
