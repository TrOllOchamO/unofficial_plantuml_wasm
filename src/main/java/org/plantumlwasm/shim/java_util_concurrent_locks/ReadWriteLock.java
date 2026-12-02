// PROVENANCE: linking shim (java.util.concurrent.locks OpenJDK signature). Category: GLUE.
/*
 * Slim java.util.concurrent.locks.ReadWriteLock for TeaVM-WASI. OpenPDF's
 * FontFactoryImp keeps a `ReadWriteLock lock = new ReentrantReadWriteLock()`
 * field; we only need the interface type to exist so the field links (the
 * single-threaded ReentrantReadWriteLock shim implements it, all no-ops).
 * Routed via mapPackageHierarchy|...java_util_concurrent_locks=...
 */
package org.plantumlwasm.shim.java_util_concurrent_locks;

public interface ReadWriteLock {
    Lock readLock();
    Lock writeLock();
}
