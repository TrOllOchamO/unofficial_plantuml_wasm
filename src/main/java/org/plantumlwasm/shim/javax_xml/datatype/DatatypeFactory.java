// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Empty stub of javax.xml.datatype.DatatypeFactory. See
 * Duration.java sibling for the package-map mechanism + reach
 * rationale. Reached by EMF code that constructs XMLDuration /
 * XMLCalendar instances - only on the LoggedGraph.serialize path
 * which is shadow-no-oped, so never executed at runtime.
 */
package org.plantumlwasm.shim.javax_xml.datatype;

public abstract class DatatypeFactory {

    public static DatatypeFactory newInstance() {
        throw new UnsupportedOperationException("DatatypeFactory stub");
    }

    public Duration newDuration(String lexicalRepresentation) {
        throw new UnsupportedOperationException("DatatypeFactory.newDuration stub");
    }

    public XMLGregorianCalendar newXMLGregorianCalendar(String lexicalRepresentation) {
        throw new UnsupportedOperationException("DatatypeFactory.newXMLGregorianCalendar stub");
    }
}
