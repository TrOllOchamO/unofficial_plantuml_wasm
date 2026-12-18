// PROVENANCE: linking shim (java.util.concurrent.locks OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Single-threaded stub of java.util.concurrent.locks.Lock interface.
 * TeaVM-WASI's classlib doesn't ship java.util.concurrent.locks,
 * so we route the whole package via teavm.properties to our shim.
 *
 * Pool's bytecode does INVOKEINTERFACE Lock.lock()/unlock(), which
 * needs an actual interface declaration so the wasm method tables
 * are emitted correctly. Without this, Pool.addEntry traps the wasm
 * at the first writeLock.lock() call (no method table for Lock).
 */
package org.plantumlwasm.shim.java_util_concurrent_locks;

public interface Lock {
    void lock();
    void lockInterruptibly();
    boolean tryLock();
    void unlock();
}
