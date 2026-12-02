// UPSTREAM: none (home-grown implementation of the W3C interfaces).
/*
 * UOE-stub base: one UnsupportedOperationException stub per method of the
 * shimmed W3C DOM interfaces. Originally generated, now maintained by hand.
 *
 * Holds UnsupportedOperationException stubs for every method declared by
 * the verbatim OpenJDK 21 W3C DOM interfaces we shim. XmlDomImpl extends
 * this base and @Override only the methods exercised by our pipeline
 * (SvgGraphics write path + JLaTeXMath config readers). Anything else
 * throws UOE at runtime, surfacing the missing-method site cleanly.
 *
 * Rationale (2026-05-11) : the previous shim of org.w3c.dom carried a
 * minimal-subset Node/Element/Document declaration. The user has since
 * asked us to vendor the full OpenJDK interfaces verbatim to keep
 * licence headers + signatures aligned with upstream. Concentrating
 * the UOE stubs here keeps XmlDomImpl focused on real logic.
 */
package org.plantumlwasm.shim.org_w3c_dom;

public abstract class XmlNodeBase implements Node, Element, Document, Attr, CharacterData, Comment, CDATASection, ProcessingInstruction, Text, NodeList, NamedNodeMap {
    @Override public String getNodeName() { throw new UnsupportedOperationException("XmlNodeBase.getNodeName - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getNodeValue() throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getNodeValue - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setNodeValue(String nodeValue) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setNodeValue - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public short getNodeType() { throw new UnsupportedOperationException("XmlNodeBase.getNodeType - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getParentNode() { throw new UnsupportedOperationException("XmlNodeBase.getParentNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public NodeList getChildNodes() { throw new UnsupportedOperationException("XmlNodeBase.getChildNodes - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getFirstChild() { throw new UnsupportedOperationException("XmlNodeBase.getFirstChild - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getLastChild() { throw new UnsupportedOperationException("XmlNodeBase.getLastChild - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getPreviousSibling() { throw new UnsupportedOperationException("XmlNodeBase.getPreviousSibling - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getNextSibling() { throw new UnsupportedOperationException("XmlNodeBase.getNextSibling - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public NamedNodeMap getAttributes() { throw new UnsupportedOperationException("XmlNodeBase.getAttributes - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Document getOwnerDocument() { throw new UnsupportedOperationException("XmlNodeBase.getOwnerDocument - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node insertBefore(Node newChild, Node refChild) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.insertBefore - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node replaceChild(Node newChild, Node oldChild) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.replaceChild - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node removeChild(Node oldChild) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeChild - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node appendChild(Node newChild) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.appendChild - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean hasChildNodes() { throw new UnsupportedOperationException("XmlNodeBase.hasChildNodes - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node cloneNode(boolean deep) { throw new UnsupportedOperationException("XmlNodeBase.cloneNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void normalize() { throw new UnsupportedOperationException("XmlNodeBase.normalize - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isSupported(String feature, String version) { throw new UnsupportedOperationException("XmlNodeBase.isSupported - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getNamespaceURI() { throw new UnsupportedOperationException("XmlNodeBase.getNamespaceURI - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getPrefix() { throw new UnsupportedOperationException("XmlNodeBase.getPrefix - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setPrefix(String prefix) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setPrefix - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getLocalName() { throw new UnsupportedOperationException("XmlNodeBase.getLocalName - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean hasAttributes() { throw new UnsupportedOperationException("XmlNodeBase.hasAttributes - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getBaseURI() { throw new UnsupportedOperationException("XmlNodeBase.getBaseURI - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public short compareDocumentPosition(Node other) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.compareDocumentPosition - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getTextContent() throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getTextContent - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setTextContent(String textContent) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setTextContent - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isSameNode(Node other) { throw new UnsupportedOperationException("XmlNodeBase.isSameNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String lookupPrefix(String namespaceURI) { throw new UnsupportedOperationException("XmlNodeBase.lookupPrefix - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isDefaultNamespace(String namespaceURI) { throw new UnsupportedOperationException("XmlNodeBase.isDefaultNamespace - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String lookupNamespaceURI(String prefix) { throw new UnsupportedOperationException("XmlNodeBase.lookupNamespaceURI - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isEqualNode(Node arg) { throw new UnsupportedOperationException("XmlNodeBase.isEqualNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Object getFeature(String feature, String version) { throw new UnsupportedOperationException("XmlNodeBase.getFeature - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Object setUserData(String key, Object data, UserDataHandler handler) { throw new UnsupportedOperationException("XmlNodeBase.setUserData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Object getUserData(String key) { throw new UnsupportedOperationException("XmlNodeBase.getUserData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getTagName() { throw new UnsupportedOperationException("XmlNodeBase.getTagName - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getAttribute(String name) { throw new UnsupportedOperationException("XmlNodeBase.getAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setAttribute(String name, String value) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void removeAttribute(String name) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr getAttributeNode(String name) { throw new UnsupportedOperationException("XmlNodeBase.getAttributeNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr setAttributeNode(Attr newAttr) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setAttributeNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr removeAttributeNode(Attr oldAttr) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeAttributeNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public NodeList getElementsByTagName(String name) { throw new UnsupportedOperationException("XmlNodeBase.getElementsByTagName - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getAttributeNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setAttributeNS(String namespaceURI, String qualifiedName, String value) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void removeAttributeNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr getAttributeNodeNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getAttributeNodeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr setAttributeNodeNS(Attr newAttr) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setAttributeNodeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public NodeList getElementsByTagNameNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getElementsByTagNameNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean hasAttribute(String name) { throw new UnsupportedOperationException("XmlNodeBase.hasAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean hasAttributeNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.hasAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public TypeInfo getSchemaTypeInfo() { throw new UnsupportedOperationException("XmlNodeBase.getSchemaTypeInfo - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setIdAttribute(String name, boolean isId) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setIdAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setIdAttributeNS(String namespaceURI, String localName, boolean isId) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setIdAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setIdAttributeNode(Attr idAttr, boolean isId) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setIdAttributeNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public DocumentType getDoctype() { throw new UnsupportedOperationException("XmlNodeBase.getDoctype - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public DOMImplementation getImplementation() { throw new UnsupportedOperationException("XmlNodeBase.getImplementation - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Element getDocumentElement() { throw new UnsupportedOperationException("XmlNodeBase.getDocumentElement - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Element createElement(String tagName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createElement - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public DocumentFragment createDocumentFragment() { throw new UnsupportedOperationException("XmlNodeBase.createDocumentFragment - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Text createTextNode(String data) { throw new UnsupportedOperationException("XmlNodeBase.createTextNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Comment createComment(String data) { throw new UnsupportedOperationException("XmlNodeBase.createComment - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public CDATASection createCDATASection(String data) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createCDATASection - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public ProcessingInstruction createProcessingInstruction(String target, String data) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createProcessingInstruction - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr createAttribute(String name) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createAttribute - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public EntityReference createEntityReference(String name) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createEntityReference - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node importNode(Node importedNode, boolean deep) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.importNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Element createElementNS(String namespaceURI, String qualifiedName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createElementNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Attr createAttributeNS(String namespaceURI, String qualifiedName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.createAttributeNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Element getElementById(String elementId) { throw new UnsupportedOperationException("XmlNodeBase.getElementById - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getInputEncoding() { throw new UnsupportedOperationException("XmlNodeBase.getInputEncoding - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getXmlEncoding() { throw new UnsupportedOperationException("XmlNodeBase.getXmlEncoding - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean getXmlStandalone() { throw new UnsupportedOperationException("XmlNodeBase.getXmlStandalone - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setXmlStandalone(boolean xmlStandalone) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setXmlStandalone - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getXmlVersion() { throw new UnsupportedOperationException("XmlNodeBase.getXmlVersion - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setXmlVersion(String xmlVersion) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setXmlVersion - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean getStrictErrorChecking() { throw new UnsupportedOperationException("XmlNodeBase.getStrictErrorChecking - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setStrictErrorChecking(boolean strictErrorChecking) { throw new UnsupportedOperationException("XmlNodeBase.setStrictErrorChecking - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getDocumentURI() { throw new UnsupportedOperationException("XmlNodeBase.getDocumentURI - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setDocumentURI(String documentURI) { throw new UnsupportedOperationException("XmlNodeBase.setDocumentURI - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node adoptNode(Node source) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.adoptNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public DOMConfiguration getDomConfig() { throw new UnsupportedOperationException("XmlNodeBase.getDomConfig - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void normalizeDocument() { throw new UnsupportedOperationException("XmlNodeBase.normalizeDocument - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node renameNode(Node n, String namespaceURI, String qualifiedName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.renameNode - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getName() { throw new UnsupportedOperationException("XmlNodeBase.getName - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean getSpecified() { throw new UnsupportedOperationException("XmlNodeBase.getSpecified - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getValue() { throw new UnsupportedOperationException("XmlNodeBase.getValue - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setValue(String value) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setValue - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Element getOwnerElement() { throw new UnsupportedOperationException("XmlNodeBase.getOwnerElement - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isId() { throw new UnsupportedOperationException("XmlNodeBase.isId - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getData() throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void setData(String data) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public int getLength() { throw new UnsupportedOperationException("XmlNodeBase.getLength - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String substringData(int offset, int count) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.substringData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void appendData(String arg) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.appendData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void insertData(int offset, String arg) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.insertData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void deleteData(int offset, int count) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.deleteData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public void replaceData(int offset, int count, String arg) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.replaceData - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getTarget() { throw new UnsupportedOperationException("XmlNodeBase.getTarget - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Text splitText(int offset) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.splitText - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public boolean isElementContentWhitespace() { throw new UnsupportedOperationException("XmlNodeBase.isElementContentWhitespace - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public String getWholeText() { throw new UnsupportedOperationException("XmlNodeBase.getWholeText - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Text replaceWholeText(String content) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.replaceWholeText - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node item(int index) { throw new UnsupportedOperationException("XmlNodeBase.item - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getNamedItem(String name) { throw new UnsupportedOperationException("XmlNodeBase.getNamedItem - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node setNamedItem(Node arg) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setNamedItem - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node removeNamedItem(String name) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeNamedItem - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node getNamedItemNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.getNamedItemNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node setNamedItemNS(Node arg) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.setNamedItemNS - not used by SvgGraphics writer or JLM XML readers"); }
    @Override public Node removeNamedItemNS(String namespaceURI, String localName) throws DOMException { throw new UnsupportedOperationException("XmlNodeBase.removeNamedItemNS - not used by SvgGraphics writer or JLM XML readers"); }
}
