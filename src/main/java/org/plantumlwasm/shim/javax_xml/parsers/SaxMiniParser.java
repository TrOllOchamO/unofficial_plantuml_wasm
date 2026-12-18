/*
 * PROVENANCE: home-grown glue (same spirit as Wat.java: a small standalone
 * engine rather than a xerces port). Category: GLUE (wasm runtime).
 *
 * Non-validating SAX parser for the SVG sprites (SvgSaxParser) under
 * TeaVM-WASI, where xerces is not linkable. Emits the SAX2 events xerces
 * would produce on a simple WELL-FORMED document:
 *   startDocument; startElement(qName + attributes in document order);
 *   characters (entities expanded, line endings normalized CRLF/CR->LF);
 *   endElement; endDocument.
 * Semantics aligned on XML 1.0 for what is OBSERVABLE by the consumer
 * (SvgSaxParser only uses qName, getLength/getQName(i)/getValue(i) and the
 * text):
 *   - attribute values: character/entity references expanded, then
 *     whitespace (tab/CR/LF) -> space (CDATA normalization, XML 1.0
 *     section 3.3.3);
 *   - CDATA sections -> characters; comments, PIs and the XML declaration
 *     ignored (no LexicalHandler);
 *   - DOCTYPE -> SAXParseException (native equivalent of the
 *     disallow-doctype-decl feature SvgSaxParser sets);
 *   - predefined entities amp/lt/gt/apos/quot + numeric &#n;/&#xn;.
 * uri/localName are reported empty: never read by SvgSaxParser (verified
 * on the 1.2026.6 bytecode: startElement/endElement do not touch them).
 */
package org.plantumlwasm.shim.javax_xml.parsers;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

import org.plantumlwasm.shim.org_xml_sax.Attributes;
import org.plantumlwasm.shim.org_xml_sax.InputSource;
import org.plantumlwasm.shim.org_xml_sax.SAXException;
import org.plantumlwasm.shim.org_xml_sax.SAXParseException;
import org.plantumlwasm.shim.org_xml_sax.helpers.DefaultHandler;

class SaxMiniParser extends SAXParser {

    private final boolean namespaceAware;

    SaxMiniParser(boolean namespaceAware) {
        this.namespaceAware = namespaceAware;
    }

    @Override public boolean isNamespaceAware() { return namespaceAware; }
    @Override public boolean isValidating()     { return false; }

    @Override
    public void parse(InputSource is, DefaultHandler dh) throws SAXException, IOException {
        Reader r = is.getCharacterStream();
        if (r == null)
            throw new SAXException("SaxMiniParser: InputSource without a characterStream "
                    + "(SvgSaxParser always passes a StringReader)");
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        new Cursor(sb.toString(), dh, namespaceAware).parseDocument();
    }

    // ------------------------------------------------------------------
    private static final class Cursor {
        private final String s;
        private final DefaultHandler h;
        private final boolean namespaceAware;
        private int p = 0;
        private final StringBuilder text = new StringBuilder();
        private final List<String> open = new ArrayList<>();

        Cursor(String s, DefaultHandler h, boolean namespaceAware) {
            this.s = s;
            this.h = h;
            this.namespaceAware = namespaceAware;
        }

        void parseDocument() throws SAXException {
            h.startDocument();
            while (p < s.length()) {
                int lt = s.indexOf('<', p);
                if (lt < 0) {
                    tail(s.substring(p));
                    break;
                }
                if (lt > p) text(s.substring(p, lt));
                p = lt;
                if (match("<?")) {
                    skipUntil("?>");                       // XML declaration / PI
                } else if (match("<!--")) {
                    skipUntil("-->");                      // comment
                } else if (match("<![CDATA[")) {
                    int end = s.indexOf("]]>", p);
                    if (end < 0) throw err("unterminated CDATA");
                    text.append(normalizeEol(s.substring(p, end)));
                    p = end + 3;
                } else if (match("<!DOCTYPE")) {
                    throw err("DOCTYPE interdit (disallow-doctype-decl)");
                } else if (match("</")) {
                    endElement();
                } else {
                    startElement();
                }
            }
            if (!open.isEmpty()) throw err("unclosed element: " + open.get(open.size() - 1));
            flushText();
            h.endDocument();
        }

        private void tail(String rest) throws SAXException {
            if (!rest.trim().isEmpty()) throw err("content outside the root element");
            p = s.length();
        }

        private void startElement() throws SAXException {
            p++; // '<'
            String name = readName();
            AttributesImpl attrs = new AttributesImpl();
            boolean selfClose = false;
            while (true) {
                skipWs();
                if (p >= s.length()) throw err("unterminated tag <" + name);
                char c = s.charAt(p);
                if (c == '>') { p++; break; }
                if (c == '/') {
                    p++;
                    expect('>');
                    selfClose = true;
                    break;
                }
                String an = readName();
                skipWs();
                expect('=');
                skipWs();
                char q = s.charAt(p);
                if (q != '"' && q != '\'') throw err("unquoted attribute value for " + an);
                p++;
                int end = s.indexOf(q, p);
                if (end < 0) throw err("unterminated attribute " + an);
                // Namespace-aware mode: xerces (namespace-prefixes=false, the
                // JAXP default) does NOT report xmlns/xmlns:* as attributes.
                boolean nsDecl = namespaceAware
                        && (an.equals("xmlns") || an.startsWith("xmlns:"));
                if (!nsDecl) attrs.add(an, normalizeAttr(s.substring(p, end)));
                p = end + 1;
            }
            flushText();
            h.startElement("", localOf(name), name, attrs);
            if (selfClose) h.endElement("", localOf(name), name);
            else open.add(name);
        }

        private void endElement() throws SAXException {
            // "</" already consumed by match()
            String name = readName();
            skipWs();
            expect('>');
            if (open.isEmpty() || !open.get(open.size() - 1).equals(name))
                throw err("fermeture inattendue </" + name + ">");
            open.remove(open.size() - 1);
            flushText();
            h.endElement("", localOf(name), name);
        }

        private void text(String raw) throws SAXException {
            if (open.isEmpty()) {
                if (!raw.trim().isEmpty()) throw err("text outside the root element");
                return;
            }
            text.append(expandEntities(normalizeEol(raw), false));
        }

        private void flushText() throws SAXException {
            if (text.length() == 0) return;
            char[] c = text.toString().toCharArray();
            h.characters(c, 0, c.length);
            text.setLength(0);
        }

        // ---- lexemes ----
        private boolean match(String tok) {
            if (s.startsWith(tok, p)) { p += tok.length(); return true; }
            return false;
        }

        private void skipUntil(String tok) throws SAXException {
            int end = s.indexOf(tok, p);
            if (end < 0) throw err("expected \"" + tok + "\"");
            p = end + tok.length();
        }

        private String readName() throws SAXException {
            int st = p;
            while (p < s.length()) {
                char c = s.charAt(p);
                if (c == '>' || c == '/' || c == '=' || isWs(c)) break;
                p++;
            }
            if (p == st) throw err("nom attendu");
            return s.substring(st, p);
        }

        private void skipWs() {
            while (p < s.length() && isWs(s.charAt(p))) p++;
        }

        private void expect(char c) throws SAXException {
            if (p >= s.length() || s.charAt(p) != c) throw err("expected '" + c + "'");
            p++;
        }

        private static boolean isWs(char c) {
            return c == ' ' || c == '\t' || c == '\n' || c == '\r';
        }

        private static String localOf(String qName) {
            int i = qName.indexOf(':');
            return i < 0 ? qName : qName.substring(i + 1);
        }

        // ---- normalisations XML 1.0 ----
        private static String normalizeEol(String v) {
            return v.replace("\r\n", "\n").replace('\r', '\n');
        }

        /** Section 3.3.3 CDATA attribute: whitespace -> space, then entities expanded. */
        private String normalizeAttr(String v) throws SAXException {
            StringBuilder b = new StringBuilder(v.length());
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                if (c == '\t' || c == '\n') b.append(' ');
                else if (c == '\r') {
                    b.append(' ');
                    if (i + 1 < v.length() && v.charAt(i + 1) == '\n') i++;
                } else b.append(c);
            }
            return expandEntities(b.toString(), true);
        }

        private String expandEntities(String v, boolean inAttr) throws SAXException {
            int amp = v.indexOf('&');
            if (amp < 0) return v;
            StringBuilder b = new StringBuilder(v.length());
            int i = 0;
            while (i < v.length()) {
                char c = v.charAt(i);
                if (c != '&') { b.append(c); i++; continue; }
                int sc = v.indexOf(';', i + 1);
                if (sc < 0) throw err("unterminated entity reference");
                String ref = v.substring(i + 1, sc);
                switch (ref) {
                    case "amp":  b.append('&');  break;
                    case "lt":   b.append('<');  break;
                    case "gt":   b.append('>');  break;
                    case "apos": b.append('\''); break;
                    case "quot": b.append('"');  break;
                    default:
                        if (ref.startsWith("#x") || ref.startsWith("#X"))
                            b.appendCodePoint(Integer.parseInt(ref.substring(2), 16));
                        else if (ref.startsWith("#"))
                            b.appendCodePoint(Integer.parseInt(ref.substring(1)));
                        else
                            throw err("unknown entity &" + ref + ";"
                                    + (inAttr ? " (attribut)" : ""));
                }
                i = sc + 1;
            }
            return b.toString();
        }

        private SAXParseException err(String msg) {
            return new SAXParseException("SaxMiniParser: " + msg + " (offset " + p + ")", null);
        }
    }

    // ------------------------------------------------------------------
    /** Attributes in document order. Consumed surface: getLength /
     *  getQName(i) / getValue(i) / getValue(qName); the rest returns the
     *  SAX contract's "absent" values. */
    private static final class AttributesImpl implements Attributes {
        private final List<String> names = new ArrayList<>();
        private final List<String> values = new ArrayList<>();

        void add(String qName, String value) { names.add(qName); values.add(value); }

        @Override public int getLength() { return names.size(); }
        @Override public String getURI(int i) { return ""; }
        @Override public String getLocalName(int i) { return Cursor.localOf(names.get(i)); }
        @Override public String getQName(int i) { return names.get(i); }
        @Override public String getType(int i) { return "CDATA"; }
        @Override public String getValue(int i) { return values.get(i); }
        @Override public int getIndex(String uri, String localName) { return -1; }
        @Override public int getIndex(String qName) { return names.indexOf(qName); }
        @Override public String getType(String uri, String localName) { return null; }
        @Override public String getType(String qName) { return null; }
        @Override public String getValue(String uri, String localName) { return null; }
        @Override public String getValue(String qName) {
            int i = names.indexOf(qName);
            return i < 0 ? null : values.get(i);
        }
    }
}
