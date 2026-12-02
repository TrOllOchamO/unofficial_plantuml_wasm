// PROVENANCE: linking shim (javax.xml OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Empty stub of javax.xml.datatype.Duration, exposed under our
 * shim package and reached at TeaVM link time via the
 * `mapPackageHierarchy|org.plantumlwasm.shim.javax_xml=javax.xml` line in
 * src/main/resources/META-INF/teavm.properties (TeaVM-WASI's classlib
 * disables javax.xml.* by default via `includePackageHierarchy|javax.
 * xml=false`, so a user-class at javax.xml.* is silently ignored -
 * we have to use the package-map indirection to slot a custom impl).
 *
 * Reached at link time only via TeaVM's conservative virtual-call
 * analysis over Object.equals / Object.hashCode (XMLDuration is one
 * of the many classes whose impls get walked). Never instantiated
 * at runtime on our render path : the only path that would is the
 * EMF resource serialisation in LoggedGraph.serialize, which our
 * shadow no-ops. Empty abstract class is enough to satisfy the linker.
 */
package org.plantumlwasm.shim.javax_xml.datatype;

public abstract class Duration {}
