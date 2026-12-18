// PROVENANCE: home-grown code (javax.xml implementation for WASI, no upstream counterpart). Category: GLUE.
/*
 * SHADOW DELTA - concrete subclass of the verbatim OpenJDK
 * {@link DocumentBuilder} for use under TeaVM-WASI where xerces is absent.
 * Implements only the surface our pipeline (JLaTeXMath config readers +
 * SvgGraphics writer) actually calls. Every other abstract method throws
 * {@link UnsupportedOperationException}.
 *
 * Runtime XML parsing is bypassed : the JLM configs are pre-parsed at BUILD
 * time by the real JDK parser (JlmDataGenerator.domBinary, the same Xerces
 * the CLI uses) and parse(InputSource) rebuilds the tree from the "<path>.dom"
 * entry keyed by the JlmStream's jar path - the verbatim jlatexmath parsers
 * run unchanged. Any other InputSource throws UOE loudly.
 */
package org.plantumlwasm.shim.javax_xml.parsers;

import org.plantumlwasm.shim.org_w3c_dom.Document;
import org.plantumlwasm.shim.org_w3c_dom.DOMImplementation;
import org.plantumlwasm.shim.org_w3c_dom.XmlDomImpl;
import org.plantumlwasm.shim.org_xml_sax.EntityResolver;
import org.plantumlwasm.shim.org_xml_sax.ErrorHandler;
import org.plantumlwasm.shim.org_xml_sax.InputSource;

class XmlDomBuilder extends DocumentBuilder {
    @Override public Document newDocument() {
        return XmlDomImpl.newDocument();
    }
    /** Pre-baked documents already rebuilt, by jar path: the jlatexmath
     *  readers are read-only (getElementsByTagName/getAttribute), the same
     *  tree can be served again (same design as the previous project). */
    private static final java.util.Map<String, Document> PREBAKED = new java.util.HashMap<>();

    @Override public Document parse(InputSource is) {
        final java.io.InputStream in = is.getByteStream();
        if (in instanceof org.plantumlwasm.embed.JlmResources.JlmStream) {
            final String path = ((org.plantumlwasm.embed.JlmResources.JlmStream) in).path;
            Document d = PREBAKED.get(path);
            if (d == null) {
                final byte[] bin = org.plantumlwasm.embed.JlmData.get(path + ".dom");
                if (bin != null) {
                    d = XmlDomImpl.fromPrebaked(bin);
                    PREBAKED.put(path, d);
                }
            }
            if (d != null) return d;
        }
        throw new UnsupportedOperationException(
                "XmlDomBuilder.parse(InputSource) - runtime XML parsing not supported; "
                + "only pre-baked JLaTeXMath configs (JlmStream + JlmData \"<path>.dom\") are served");
    }
    @Override public boolean isNamespaceAware() { return false; }
    @Override public boolean isValidating()     { return false; }
    @Override public void setEntityResolver(EntityResolver er) {}
    @Override public void setErrorHandler(ErrorHandler eh)     {}
    @Override public DOMImplementation getDOMImplementation() {
        throw new UnsupportedOperationException("XmlDomBuilder.getDOMImplementation - not used");
    }
}
