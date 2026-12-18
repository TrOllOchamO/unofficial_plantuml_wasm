// PROVENANCE: home-grown code (javax.xml implementation for WASI, no upstream counterpart). Category: GLUE.
/*
 * SHADOW DELTA - concrete subclass of the verbatim OpenJDK
 * {@link DocumentBuilderFactory}. The upstream FactoryFinder.find chain
 * does service-loader + reflection lookup of
 * com.sun.org.apache.xerces.internal.jaxp.DocumentBuilderFactoryImpl,
 * neither of which links under TeaVM-WASI. We replace that with a
 * direct instantiation in DocumentBuilderFactory.newInstance().
 *
 * Implements the configuration knobs JLaTeXMath actually sets
 * (setIgnoringElementContentWhitespace, setIgnoringComments) as no-ops :
 * since runtime parsing is bypassed (see {@link XmlDomBuilder}), the
 * settings have no observable effect.
 */
package org.plantumlwasm.shim.javax_xml.parsers;

class XmlDomBuilderFactory extends DocumentBuilderFactory {
    @Override public DocumentBuilder newDocumentBuilder() {
        return new XmlDomBuilder();
    }
    @Override public void setAttribute(String name, Object value) {}
    @Override public Object getAttribute(String name) { return null; }
    @Override public void setFeature(String name, boolean value) {}
    @Override public boolean getFeature(String name) { return false; }
}
