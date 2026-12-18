// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.javax_xml.transform;

import org.plantumlwasm.shim.javax_xml.transform.dom.DOMSource;
import org.plantumlwasm.shim.javax_xml.transform.stream.StreamResult;
import org.plantumlwasm.shim.org_w3c_dom.XmlDomImpl;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public abstract class Transformer {
    protected final Map<String, String> props = new HashMap<>();
    protected Transformer() {}

    public void setOutputProperty(String name, String value) { props.put(name, value); }
    public String getOutputProperty(String name) { return props.get(name); }
    public void setOutputProperties(java.util.Properties oformat) {}

    /**
     * Serialise a {@link DOMSource} into a {@link StreamResult}. Only that
     * source/result pair is supported (upstream SvgGraphics uses nothing else).
     */
    public abstract void transform(Source source, Result result) throws TransformerException;

    /** Default inline concrete transformer: serialise our XmlDomImpl tree. */
    public static Transformer createDefault() {
        return new Transformer() {
            @Override
            public void transform(Source source, Result result) throws TransformerException {
                if (!(source instanceof DOMSource)) {
                    throw new TransformerException("source must be DOMSource, got " + source);
                }
                if (!(result instanceof StreamResult)) {
                    throw new TransformerException("result must be StreamResult, got " + result);
                }
                Object node = ((DOMSource) source).getNode();
                if (!(node instanceof XmlDomImpl)) {
                    throw new TransformerException("DOMSource node must be an XmlDomImpl");
                }
                try {
                    transformImpl((XmlDomImpl) node, (StreamResult) result);
                } catch (XmlDomImpl.InvalidXmlCharException e) {
                    // DIV-019 v2: same exception chain as the CLI's JAXP
                    // serializer (message text included), so the crash panel
                    // headline and its "Caused by" line are byte-aligned.
                    throw new TransformerException(
                            new org.plantumlwasm.shim.org_xml_sax.SAXException(
                                    "An invalid XML character (Unicode: 0x"
                                    + Integer.toHexString(e.code)
                                    + ") was found in the node's character data content."));
                }
            }

            private void transformImpl(XmlDomImpl root, StreamResult result)
                    throws TransformerException {
                Object node = root;
                StringBuilder sb = new StringBuilder(4096);
                // XML declaration. The JDK identity transformer emits it unless
                // OutputKeys.OMIT_XML_DECLARATION="yes". SvgGraphics keeps the
                // declaration ON but strips it afterwards with a regex and
                // prepends its own <?plantuml?> PI, so emitting it here is safe
                // for SVG (regex removes it) and required for XMI/SCXML/GraphML
                // (which rely on the transformer for the prolog). Form & spacing
                // match OpenJDK ToStream: `<?xml version="1.0" encoding="ENC"?>`
                // immediately followed by the root (no newline), with optional
                // ` standalone="yes|no"` only when that property was set.
                final String omit = props.get("omit-xml-declaration");
                if (!"yes".equals(omit)) {
                    final String enc = props.containsKey("encoding")
                            ? props.get("encoding") : "UTF-8";
                    sb.append("<?xml version=\"1.0\" encoding=\"").append(enc).append('"');
                    final String standalone = props.get("standalone");
                    if (standalone != null) sb.append(" standalone=\"").append(standalone).append('"');
                    sb.append("?>");
                }
                // indent="yes" → 4-space pretty-print (OpenJDK default
                // indent-amount). Anything else → compact (SVG path).
                final int indent = "yes".equals(props.get("indent")) ? 4 : -1;
                ((XmlDomImpl) node).toXml(sb, indent, 0);
                // OpenJDK ToStream terminates an indented document with a final
                // newline after the root end tag. SVG (indent off) gets none.
                if (indent >= 0) sb.append('\n');
                OutputStream os = ((StreamResult) result).getOutputStream();
                try {
                    os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new TransformerException(e);
                }
            }
        };
    }
}
