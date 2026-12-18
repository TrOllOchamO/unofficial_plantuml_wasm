// PROVENANCE: linking shim (java.util.concurrent.locks OpenJDK21 signatures, our implementation). Category: GLUE.
/*
 * Single-threaded stub of java.util.concurrent.locks.ReentrantReadWriteLock.
 * TeaVM-WASI runs single-threaded, so every read/write lock is a no-op ;
 * the underlying critical sections can never see concurrent access.
 *
 * Routed via `mapPackageHierarchy|org.plantumlwasm.shim.java_util_concurrent_locks=
 * java.util.concurrent.locks` in teavm.properties. Reached by ELK's
 * registries (e.g. org.eclipse.elk.core.LayoutMetaDataService) for
 * thread-safe option-registry initialisation. The JDK's API has
 * separate ReadLock / WriteLock nested types ; callers may downcast
 * the return values, so we preserve those nested types here.
 */
package org.plantumlwasm.shim.java_util_concurrent_locks;

public class ReentrantReadWriteLock implements ReadWriteLock {

    private final ReadLock readLock = new ReadLock();
    private final WriteLock writeLock = new WriteLock();

    public ReentrantReadWriteLock() {}

    public ReentrantReadWriteLock(boolean fair) {}

    public ReadLock readLock() {
        return readLock;
    }

    public WriteLock writeLock() {
        return writeLock;
    }

    /*
     * No-op lock - single-threaded wasm, no actual contention. MUST
     * implement the Lock interface so callers that do
     * `INVOKEINTERFACE Lock.lock()` (e.g. EMF's Pool.addEntry,
     * Pool.doIntern) find a valid method-table entry. Without the
     * `implements Lock`, the wasm traps the first Lock.lock() call
     * via missing interface dispatch.
     */
    public static class ReadLock implements Lock {
        public void lock() {}
        public void lockInterruptibly() {}
        public boolean tryLock() { return true; }
        public void unlock() {}
    }

    public static class WriteLock implements Lock {
        public void lock() {}
        public void lockInterruptibly() {}
        public boolean tryLock() { return true; }
        public void unlock() {}
        public boolean isHeldByCurrentThread() { return false; }
        public int getHoldCount() { return 0; }
    }
}
