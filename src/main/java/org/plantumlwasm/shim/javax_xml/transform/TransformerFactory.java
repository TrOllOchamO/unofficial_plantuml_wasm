// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
package org.plantumlwasm.shim.javax_xml.transform;

public abstract class TransformerFactory {
    protected TransformerFactory() {}

    public static TransformerFactory newInstance() {
        return new TransformerFactory() {
            @Override
            public Transformer newTransformer() throws TransformerConfigurationException {
                return Transformer.createDefault();
            }
        };
    }

    public abstract Transformer newTransformer() throws TransformerConfigurationException;
    public void setAttribute(String name, Object value) {}
    public Object getAttribute(String name) { return null; }
    public void setFeature(String name, boolean value) {}
    public boolean getFeature(String name) { return false; }
}
