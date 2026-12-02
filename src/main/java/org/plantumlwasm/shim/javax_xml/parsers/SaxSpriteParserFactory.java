// PROVENANCE: home-grown code (javax.xml implementation for WASI, no upstream counterpart). Category: GLUE.
/*
 * SHADOW DELTA - concrete SAXParserFactory backed by {@link SaxMiniParser}.
 * The features set by SvgSaxParser (disallow-doctype-decl,
 * external-general/parameter-entities) are accepted: the mini-parser
 * REJECTS DOCTYPEs anyway and resolves no external entity, which is exactly
 * the state those features ask xerces for.
 */
package org.plantumlwasm.shim.javax_xml.parsers;

class SaxSpriteParserFactory extends SAXParserFactory {

    @Override public SAXParser newSAXParser() {
        return new SaxMiniParser(isNamespaceAware());
    }

    @Override public void setFeature(String name, boolean value) {
        // see header: behaviors already native to the mini-parser.
    }

    @Override public boolean getFeature(String name) {
        return false;
    }
}
