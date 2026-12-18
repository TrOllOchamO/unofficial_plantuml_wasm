// UPSTREAM: none (home-grown implementation of the W3C interfaces).
package org.plantumlwasm.shim.org_w3c_dom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Concrete backing for all org.w3c.dom interfaces. One type, discriminated
 * by {@link #kind}. Uses simple primitives (no XmlNode dep) because TeaVM
 * will rename refs from {@code org.plantumlwasm.shim.org_w3c_dom.*} to this package via
 * {@code mapPackageHierarchy|org.w3c.dom=org.plantumlwasm.shim.org_w3c_dom}.
 *
 * <p>Inherits {@link XmlNodeBase} which provides UnsupportedOperationException
 * stubs for every method declared by the verbatim OpenJDK 25 W3C DOM
 * interfaces. We only override the subset our pipeline actually exercises :
 * the SvgGraphics write path (Document factory methods, appendChild,
 * setAttribute, setTextContent, toXml serialisation) and the JLaTeXMath
 * config reader path (getDocumentElement, getElementsByTagName, getAttribute,
 * getAttributes, getNodeType, getChildNodes, Attr.getName/getValue,
 * NamedNodeMap.item/getLength, NodeList.item/getLength).
 */
public class XmlDomImpl extends XmlNodeBase {

    static final int KIND_DOCUMENT = 0;
    static final int KIND_ELEMENT  = 1;
    static final int KIND_CDATA    = 2;
    static final int KIND_PI       = 3;
    static final int KIND_COMMENT  = 4;
    static final int KIND_ATTR     = 5;

    final int kind;
    final String tagName;
    String data;
    final Map<String, String> attrs = new LinkedHashMap<>();
    final List<XmlDomImpl> children = new ArrayList<>();
    XmlDomImpl parent = null;
    String textContent = null;

    XmlDomImpl(int kind, String tagOrTarget, String data) {
        this.kind = kind;
        this.tagName = tagOrTarget;
        this.data = data;
    }

    @Override public Element createElement(String tagName) { return new XmlDomImpl(KIND_ELEMENT, tagName, null); }
    @Override public CDATASection createCDATASection(String data) { return new XmlDomImpl(KIND_CDATA, null, data); }
    @Override public Comment createComment(String data) { return new XmlDomImpl(KIND_COMMENT, null, data); }
    @Override public ProcessingInstruction createProcessingInstruction(String target, String data) {
        return new XmlDomImpl(KIND_PI, target, data);
    }
    @Override public void setXmlStandalone(boolean b) {}
    // XMI/SCXML export (XmiClassDiagramAbstract, StateDiagramScxmlMaker) pins
    // the XML version on the freshly created document via
    // Document.setXmlVersion("1.0"). SvgGraphics never calls it, so the
    // XmlNodeBase default stubs it to throw - which silently aborted the
    // XMI/SCXML DOM build (UnsupportedOperationException swallowed by
    // CrashReportHandler → empty output). Our serialiser never emits the
    // `<?xml …?>` prolog (the upstream JAXP transformer's declaration is added
    // separately by the maker), so the version is informational: accept and
    // ignore it (no-op).
    @Override public void setXmlVersion(String v) {}

    @Override public Node appendChild(Node child) {
        // Match W3C DOM Node.appendChild semantics : if `child` is already
        // attached to a parent, detach it first. Without this, simpleElement
        // → defs.appendChild patterns (SvgGraphics.getPathHover, getStyles
        // ForInteractiveMode) leave the element registered as both a root
        // child AND a defs child, so the serialiser emits it twice - caught
        // 2026-05-08 on svg-001 where `<style>path:hover</style>` appeared
        // both inside <defs> (correct) and again before </svg> (extra copy).
        if (child instanceof XmlDomImpl) {
            XmlDomImpl impl = (XmlDomImpl) child;
            if (impl.parent != null && impl.parent != this) {
                impl.parent.children.remove(impl);
            }
            impl.parent = this;
            if (!children.contains(impl)) {
                children.add(impl);
            }
        }
        return child;
    }
    @Override public Node getFirstChild() { return children.isEmpty() ? null : children.get(0); }

    @Override public void setAttribute(String name, String value) { attrs.put(name, value); }
    @Override public void setTextContent(String text) { this.textContent = text; }
    @Override public String getTagName() { return tagName; }

    // ---- DOM read-side (JLaTeXMath config parsing) ----

    @Override public short getNodeType() {
        switch (kind) {
            case KIND_DOCUMENT: return Node.DOCUMENT_NODE;
            case KIND_ELEMENT:  return Node.ELEMENT_NODE;
            case KIND_CDATA:    return Node.CDATA_SECTION_NODE;
            case KIND_PI:       return Node.PROCESSING_INSTRUCTION_NODE;
            case KIND_COMMENT:  return Node.COMMENT_NODE;
            case KIND_ATTR:     return Node.ATTRIBUTE_NODE;
            default:            return 0;
        }
    }

    @Override public NodeList getChildNodes() {
        // Returns a live-ish snapshot - JLaTeXMath only reads, never mutates.
        final List<XmlDomImpl> snapshot = new ArrayList<>(children);
        return new NodeList() {
            @Override public Node item(int i) { return i < 0 || i >= snapshot.size() ? null : snapshot.get(i); }
            @Override public int getLength() { return snapshot.size(); }
        };
    }

    @Override public Element getDocumentElement() {
        for (XmlDomImpl c : children) if (c.kind == KIND_ELEMENT) return c;
        return null;
    }

    @Override public String getAttribute(String name) {
        // DOM Level 1 : returns empty string when attribute is absent
        // (not null) - caller's code does `getAttribute(x).isEmpty()` checks.
        final String v = attrs.get(name);
        return v == null ? "" : v;
    }

    @Override public NamedNodeMap getAttributes() {
        // Materialise attrs as Attr nodes in iteration order.
        final List<XmlDomImpl> snapshot = new ArrayList<>(attrs.size());
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            XmlDomImpl a = new XmlDomImpl(KIND_ATTR, e.getKey(), e.getValue());
            snapshot.add(a);
        }
        return new XmlNodeBase() {
            @Override public Node item(int i) { return i < 0 || i >= snapshot.size() ? null : snapshot.get(i); }
            @Override public int getLength() { return snapshot.size(); }
        };
    }

    @Override public NodeList getElementsByTagName(String name) {
        final List<XmlDomImpl> out = new ArrayList<>();
        final boolean wild = "*".equals(name);
        collectByTag(this, name, wild, out);
        return new XmlNodeBase() {
            @Override public Node item(int i) { return i < 0 || i >= out.size() ? null : out.get(i); }
            @Override public int getLength() { return out.size(); }
        };
    }

    private static void collectByTag(XmlDomImpl node, String name, boolean wild, List<XmlDomImpl> out) {
        // Descendant order, document order. JLM iterates these to walk
        // <Symbol>, <Char>, <Kern>, etc. configs.
        for (XmlDomImpl c : node.children) {
            if (c.kind == KIND_ELEMENT && (wild || name.equals(c.tagName))) {
                out.add(c);
            }
            if (c.kind == KIND_ELEMENT) collectByTag(c, name, wild, out);
        }
    }

    // Attr-only: getName + getValue (kind == KIND_ATTR uses tagName / data
    // as carriers because we re-use this single class for every DOM node
    // type).
    @Override public String getName()  { return tagName; }
    @Override public String getValue() { return data; }

    public static Document newDocument() { return new XmlDomImpl(KIND_DOCUMENT, null, null); }

    /** Rebuilds the Document from a DOM PRE-BAKED at build time
     *  (JlmDataGenerator.domBinary: the real JDK parser ran at build time,
     *  here we only re-read elements + attributes in document order).
     *  Format: writeUTF(tag), short nAttrs, [writeUTF(name), writeUTF(val)]*,
     *  int nChildren, recursive. */
    public static Document fromPrebaked(byte[] bin) {
        try (java.io.DataInputStream in = new java.io.DataInputStream(
                new java.io.ByteArrayInputStream(bin))) {
            XmlDomImpl doc = new XmlDomImpl(KIND_DOCUMENT, null, null);
            XmlDomImpl root = readPrebakedElement(in);
            root.parent = doc;
            doc.children.add(root);
            return doc;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("unreadable pre-baked DOM", e);
        }
    }

    private static XmlDomImpl readPrebakedElement(java.io.DataInputStream in)
            throws java.io.IOException {
        XmlDomImpl el = new XmlDomImpl(KIND_ELEMENT, in.readUTF(), null);
        final int nAttrs = in.readShort();
        for (int i = 0; i < nAttrs; i++) el.attrs.put(in.readUTF(), in.readUTF());
        final int nKids = in.readInt();
        for (int i = 0; i < nKids; i++) {
            XmlDomImpl c = readPrebakedElement(in);
            c.parent = el;
            el.children.add(c);
        }
        return el;
    }

    /**
     * Serialise this node (and its subtree) into the given builder. Used by
     * the shim javax.xml.transform.Transformer to implement
     * {@code transform(DOMSource, StreamResult)} without pulling the real
     * JDK XML stack. Matches basic upstream PlantUML semantics: attribute
     * and text values are XML-escaped, {@code ]]>} inside CDATA is split.
     */
    public void toXml(StringBuilder sb) {
        toXml(sb, -1, 0);
    }

    /**
     * Serialise with optional pretty-print indentation.
     *
     * @param indentAmount spaces per nesting level when {@code >= 0}
     *                     (OutputKeys.INDENT="yes" → 4, JDK default), or
     *                     {@code -1} for compact / no indentation (SVG path).
     * @param depth current nesting depth (callers pass 0).
     *
     * <p>The indented form mirrors OpenJDK's identity-transformer serialiser
     * (com.sun.org.apache.xml.internal.serializer.ToStream, indent=yes,
     * indent-amount=4) used by PlantUML's XMI/SCXML/GraphML exporters :
     * an element whose children are all elements puts each child on its own
     * line indented by {@code depth*indentAmount} and its end tag on a fresh
     * indented line ; an element with text content (or no children) stays on a
     * single line ({@code <tag>text</tag>} / {@code <tag/>}). Verified
     * byte-for-byte against {@code java -jar plantuml.jar -txmi}.
     */
    public void toXml(StringBuilder sb, int indentAmount, int depth) {
        switch (kind) {
            case KIND_DOCUMENT:
                for (XmlDomImpl c : children) c.toXml(sb, indentAmount, depth);
                break;
            case KIND_ELEMENT:
                sb.append('<');
                appendName(sb, tagName);
                // Match JDK's javax.xml.transform.Transformer attribute
                // ordering byte-for-byte : xmlns first, xmlns:* (sorted)
                // next, then everything else alphabetically. PlantUML CLI
                // emits SVGs through that path, so anything else means
                // every diagram diffs from refs purely on attribute
                // ordering even when the values are identical (visible
                // by `diff` on any Compare.java-PERFECT entry - same text,
                // shuffled attrs).
                List<String> keys = new ArrayList<>(attrs.keySet());
                keys.sort(XmlDomImpl::compareAttrNames);
                for (String k : keys) {
                    sb.append(' ');
                    appendName(sb, k);
                    sb.append("=\"");
                    escapeAttr(sb, attrs.get(k));
                    sb.append('"');
                }
                if (children.isEmpty() && textContent == null) {
                    sb.append("/>");
                } else {
                    sb.append('>');
                    if (textContent != null) escapeText(sb, textContent);
                    // Indent only when pretty-printing AND every child is an
                    // element (JDK suppresses indentation for mixed/text
                    // content - leaf elements with text stay inline).
                    final boolean doIndent = indentAmount >= 0
                            && !children.isEmpty() && indentsChildren();
                    for (XmlDomImpl c : children) {
                        if (doIndent) {
                            sb.append('\n');
                            appendIndent(sb, indentAmount * (depth + 1));
                        }
                        c.toXml(sb, indentAmount, depth + 1);
                    }
                    if (doIndent) {
                        sb.append('\n');
                        appendIndent(sb, indentAmount * depth);
                    }
                    sb.append("</");
                    appendName(sb, tagName);
                    sb.append('>');
                }
                break;
            case KIND_CDATA:
                sb.append("<![CDATA[");
                int i = 0;
                while (i < data.length()) {
                    int j = data.indexOf("]]>", i);
                    if (j < 0) { sb.append(data, i, data.length()); break; }
                    sb.append(data, i, j).append("]]]]><![CDATA[>");
                    i = j + 3;
                }
                sb.append("]]>");
                break;
            case KIND_PI:
                sb.append("<?");
                appendName(sb, tagName);
                if (data != null && !data.isEmpty()) sb.append(' ').append(data);
                sb.append("?>");
                break;
            case KIND_COMMENT:
                // Upstream SvgGraphics.getTransformer sets OutputKeys.ENCODING
                // = "us-ascii", so non-ASCII chars inside comments are replaced
                // with `?` (lossy fallback). We can't use numeric entities
                // (`&#nnnn;` is not interpreted in `<!-- -->`) so we have to
                // do the same lossy replacement here. Caught on salt-032
                // where PlantUML's internal U+E100 separator chars appeared
                // verbatim in the `<!--link …-->` summary comment.
                sb.append("<!--");
                final String safe = data.replace("--", "- -");
                for (int k = 0; k < safe.length(); k++) {
                    final char ch = safe.charAt(k);
                    sb.append(ch < 0x80 ? ch : '?');
                }
                sb.append("-->");
                break;
        }
    }

    /** True when this element's children should be pretty-printed on their own
     *  indented lines. The JDK identity serialiser indents around structural
     *  children (elements, comments) but keeps an element inline when it
     *  carries character data (text content / CDATA = mixed content). So we
     *  indent iff there is no text content and every child is an element or a
     *  comment. Verified against {@code -txmi} (text-only `<XMI.exporter>` stays
     *  inline) and {@code -tscxml} (comment-only `<state>` gets indented). */
    private boolean indentsChildren() {
        if (textContent != null) return false;
        for (XmlDomImpl c : children)
            if (c.kind != KIND_ELEMENT && c.kind != KIND_COMMENT) return false;
        return true;
    }

    /** A name goes to the serializer's us-ascii writer as it is (no
     *  character reference can stand in a name), whose encoder replaces a
     *  character it cannot map with '?' (measured on the JDK's serializer).
     *  PlantUML lowercases attribute names with the default locale, which
     *  gives "data-source-l?ne" under Turkish. */
    private static void appendName(StringBuilder sb, String name) {
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            sb.append(c < 0x80 ? c : '?');
        }
    }

    private static void appendIndent(StringBuilder sb, int spaces) {
        for (int i = 0; i < spaces; i++) sb.append(' ');
    }

    /** xmlns / xmlns:* first (in their own subgroup, sorted), then
     *  everything else alphabetically. Mirrors the JDK
     *  Transformer's serialiser exactly so SVGs round-trip
     *  byte-equivalent against PlantUML CLI's refs. */
    private static int compareAttrNames(String a, String b) {
        int ra = nsRank(a);
        int rb = nsRank(b);
        if (ra != rb) return ra - rb;
        return a.compareTo(b);
    }
    private static int nsRank(String name) {
        if (name.equals("xmlns")) return 0;
        if (name.startsWith("xmlns:")) return 1;
        return 2;
    }

    // Escape rules below mirror OpenJDK 17's
    // com.sun.org.apache.xml.internal.serializer.ToStream + CharInfo, with
    // OutputKeys.ENCODING="us-ascii" (PlantUML's SvgGraphics.getTransformer
    // setting). Two reference points :
    //   - ToStream.isCharacterInC0orC1Range:1586 - C0/C1 numeric-ref set
    //     is `(0x01-0x1F excl TAB/LF/CR) ∪ (0x7F-0x9F)`.
    //   - CharInfo.<init>:319-356 - XMLEntities.properties only defines
    //     `lt gt amp quot` (no `apos`); `"` is forced clean in text;
    //     TAB is forced special in attrs (XML method only).
    // Anything ≥ 0xA0 falls through us-ascii's `escapingNotNeeded(ch)
    // = ch <= 0x7F` → numeric ref via writeCharRef.
    private static boolean isC0orC1(char c) {
        // DIV-017 : include U+0000 (NUL). Upstream's serializer escapes NUL as
        // `&#0;` like the other C0 controls ; we used to start at 0x01, leaking
        // a raw NUL byte (which also breaks the SVG / Typst). Tab/LF/CR are
        // still excluded here (handled literally or as &#9;/&#10;/&#13; by the
        // callers).
        // DIV-019 amends DIV-017: characters outside XML 1.0's Char
        // production NO LONGER come through here - rejectIfNotXmlChar rejects
        // them BEFORE (the Temurin 25 serializer of the refs CRASHES on them,
        // measured on the 1.2026.6 CLI: &#0;..&#8;/&#11;/&#12;/&#14;..&#31;
        // would be invalid XML anyway). Only the C1s remain.
        return (c >= 0x00 && c <= 0x1F && c != '\t' && c != '\n' && c != '\r')
                || (c >= 0x7F && c <= 0x9F);
    }

    /** DIV-019: XML 1.0 Char production (section 2.2) - #x9 #xA #xD,
     *  #x20-#xD7FF, #xE000-#xFFFD (surrogates handled separately, see
     *  DIV-018). The JDK 25 JAXP serializer (the CLI refs' one) THROWS on any
     *  character outside this production (measured:
     *  U+0000-U+0008/U+000B/U+000C/U+000E-U+001F, U+FFFE, U+FFFF -> PlantUML
     *  crash screen; U+007F-U+009F and the noncharacters U+FDD0.. remain
     *  valid &#N;). We reproduce the BEHAVIOR (rejection): never invalid XML
     *  in the output; the exception climbs to the upstream error machinery
     *  like on the CLI (json-012). */
    /** Typed rejection (DIV-019 v2): carries the character's code so the
     *  Transformer shim rebuilds the SAME exception chain as the
     *  CLI's JAXP serializer (TransformerException <- SAXException,
     *  identical text) -- the json-012 crash panel becomes line-by-line
     *  aligned outside env/stack. Subtype of IllegalArgumentException: the
     *  existing catchers are unchanged. */
    public static final class InvalidXmlCharException extends IllegalArgumentException {
        public final char code;
        InvalidXmlCharException(char c) {
            super("Invalid XML character: U+" + Integer.toHexString(c));
            this.code = c;
        }
    }

    private static void rejectIfNotXmlChar(char c) {
        boolean valid = c == '\t' || c == '\n' || c == '\r'
                || (c >= 0x20 && c <= 0xD7FF)
                || (c >= 0xE000 && c <= 0xFFFD);
        if (!valid && !Character.isSurrogate(c))
            throw new InvalidXmlCharException(c);
    }

    private static int appendSurrogateOrChar(StringBuilder sb, String s, int i) {
        char c = s.charAt(i);
        // High+low surrogate pair → single supplementary codepoint ref.
        // Emitting each half as its own `&#5535N;` produces invalid XML
        // and breaks downstream SVG parsing (caught on emoji json-011).
        if (Character.isHighSurrogate(c) && i + 1 < s.length()
                && Character.isLowSurrogate(s.charAt(i + 1))) {
            int cp = Character.toCodePoint(c, s.charAt(i + 1));
            sb.append("&#").append(cp).append(';');
            return i + 1;
        }
        // DIV-018 : a lone/unpaired UTF-16 surrogate is not a valid XML
        // character - emitting `&#5535N;` produces invalid XML. Upstream's JDK
        // XML serializer throws (IOException "Invalid UTF-16 surrogate detected")
        // → PlantUML crash screen. Mirror that *behaviour* (reject) instead of
        // silently producing invalid output : throw a RuntimeException that
        // render()'s outer catch turns into a graceful error panel (no trap, no
        // invalid XML). The byte output can't match upstream's crash screen
        // (it embeds a JVM stack trace) → harness classifies this UPSTREAM_CRASH.
        if (Character.isSurrogate(c)) {
            throw new IllegalArgumentException(
                    "Invalid UTF-16 surrogate detected: " + Integer.toHexString(c));
        }
        rejectIfNotXmlChar(c);   // DIV-019 : U+FFFE/U+FFFF hors production Char
        appendNumericEntity(sb, c);
        return i;
    }

    private static void escapeAttr(StringBuilder sb, String s) {
        // ToStream.writeAttrString:2040 :
        //   if (escapingNotNeeded(ch) && !isSpecialAttrChar(ch))
        //       writer.write(ch);  // literal
        //   else accumDefaultEscape(...);
        // isSpecialAttrChar in attrs comes from `isSpecialAttrASCII[ch] =
        // get(ch)` (CharInfo:341). The bitset has the entity-table chars
        // (`<>&"`) AND the explicit `set(S_LINEFEED)` + `set(S_CARRIAGE
        // RETURN)` calls at CharInfo:200-201 - so LF / CR ARE special
        // in attrs and emit numeric refs (`&#10;` / `&#13;`). XML method
        // also forces TAB special (CharInfo:355) → `&#9;`.
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') sb.append("&lt;");
            else if (c == '>') sb.append("&gt;");
            else if (c == '&') sb.append("&amp;");
            else if (c == '"') sb.append("&quot;");
            else if (c == '\t') sb.append("&#9;");
            else if (c == '\n') sb.append("&#10;");
            else if (c == '\r') sb.append("&#13;");
            else if (isC0orC1(c)) { rejectIfNotXmlChar(c); sb.append("&#").append((int) c).append(';'); }
            else if (c > 0x7F) i = appendSurrogateOrChar(sb, s, i);
            else sb.append(c);
        }
    }

    private static void escapeText(StringBuilder sb, String s) {
        // ToStream.outputCharacters:1494 + accumDefaultEscape:1745. Special
        // text chars are `<>&` (entity table minus `"` which is forced
        // clean). `\r` is in the entity-replacement path because XML
        // 1.0 normalises CRLF/CR/LF → LF on parse, so a literal CR
        // would silently round-trip as LF (json-005 / 021 fallout).
        // OpenJDK's accumDefaultEscape writes `&#13;` for CR explicitly.
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '<') sb.append("&lt;");
            else if (c == '>') sb.append("&gt;");
            else if (c == '&') sb.append("&amp;");
            else if (c == '\r') sb.append("&#13;");
            else if (isC0orC1(c)) { rejectIfNotXmlChar(c); sb.append("&#").append((int) c).append(';'); }
            else if (c > 0x7F) i = appendSurrogateOrChar(sb, s, i);
            else sb.append(c);
        }
    }

    /** Matches OpenJDK's default Transformer output (no explicit encoding
     *  set → ASCII + numeric character references for anything above
     *  U+007F). The CLI writes text via javax.xml.transform.Transformer,
     *  so aligning this serialiser with its output is what takes us from
     *  raw-UTF-8 (`任`) to the entity form (`&#20219;`) - visible on
     *  CJK in regex-010 and on `&#160;` (NBSP) throughout the corpus. */
    private static void appendNumericEntity(StringBuilder sb, char c) {
        sb.append("&#").append((int) c).append(';');
    }
}
