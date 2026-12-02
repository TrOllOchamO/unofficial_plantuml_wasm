// PROVENANCE: linking shim (java.io OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Empty stub of java.io.ObjectInputStream. Reached only via EMF's
 * Java-serialisation paths (XMLDuration / XMLCalendar have readObject
 * / writeObject methods) ; runtime is dead because the wasm renderer
 * never deserialises ELK graphs. TeaVM-WASI's classlib doesn't ship
 * the Java-serialisation API, hence the link error pre-stub.
 *
 * Routed via the `mapPackageHierarchy|org.plantumlwasm.shim.java_io=java.io`
 * line in src/main/resources/META-INF/teavm.properties - TeaVM
 * substitutes our shim when bytecode references java.io.ObjectInputStream.
 */
package org.plantumlwasm.shim.java_io;

public abstract class ObjectInputStream {

    protected ObjectInputStream() {}

    public ObjectInputStream(java.io.InputStream in) {
        throw new UnsupportedOperationException("ObjectInputStream stub");
    }

    public final Object readObject() {
        throw new UnsupportedOperationException("ObjectInputStream.readObject stub");
    }
}
