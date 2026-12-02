// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * SHADOW DELTA - slim javax.xml.parsers.SAXParser for TeaVM-WASI.
 * Surface = the single call of net.sourceforge.plantuml.svg.parser.
 * SvgSaxParser: parse(InputSource, DefaultHandler). The rest of the JDK
 * surface (parse(File/String/InputStream...), getXMLReader, properties) is
 * not linked and does not exist here.
 */
package org.plantumlwasm.shim.javax_xml.parsers;

import java.io.IOException;

import org.plantumlwasm.shim.org_xml_sax.InputSource;
import org.plantumlwasm.shim.org_xml_sax.SAXException;
import org.plantumlwasm.shim.org_xml_sax.helpers.DefaultHandler;

public abstract class SAXParser {

    protected SAXParser() {
    }

    public abstract void parse(InputSource is, DefaultHandler dh)
            throws SAXException, IOException;

    public abstract boolean isNamespaceAware();

    public abstract boolean isValidating();
}
