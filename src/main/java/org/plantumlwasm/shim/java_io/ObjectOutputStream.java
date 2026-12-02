// PROVENANCE: linking shim (java.io OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Empty stub of java.io.ObjectOutputStream. See ObjectInputStream
 * sibling for the rationale (EMF Java-serialisation paths, runtime
 * dead under our wasm).
 */
package org.plantumlwasm.shim.java_io;

public abstract class ObjectOutputStream {

    protected ObjectOutputStream() {}

    public ObjectOutputStream(java.io.OutputStream out) {
        throw new UnsupportedOperationException("ObjectOutputStream stub");
    }

    public final void writeObject(Object obj) {
        throw new UnsupportedOperationException("ObjectOutputStream.writeObject stub");
    }

    public void close() {}
}
