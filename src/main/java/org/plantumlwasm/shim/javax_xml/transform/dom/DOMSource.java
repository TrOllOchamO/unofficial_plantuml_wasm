// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.javax_xml.transform.dom;

import org.plantumlwasm.shim.javax_xml.transform.Source;
import org.plantumlwasm.shim.org_w3c_dom.Node;

public class DOMSource implements Source {
    private final Node node;
    public DOMSource(Node node) { this.node = node; }
    public Node getNode() { return node; }
}
