// PROVENANCE: linking shim (OpenJDK21 sun.java2d signatures, our implementation). Category: GLUE.
/*
 * Minimal shim for sun.java2d.Disposer.
 *
 * Upstream Disposer wires reference queues to native resource cleanup
 * (GPU buffer handles, font strikes, etc.). FontDesignMetrics uses it to
 * reclaim its KeyReference entries - in our build the strike cache is
 * trivially fixed-size (MAXRECENT=5) so we can skip the finalization and
 * just provide a link-compatible no-op.
 */
package org.plantumlwasm.shim.sun_java2d;

import java.lang.ref.ReferenceQueue;

public final class Disposer {

    public interface PollDisposable {}

    private static final ReferenceQueue<Object> queue = new ReferenceQueue<>();

    private Disposer() {}

    public static ReferenceQueue<Object> getQueue() {
        return queue;
    }

    public static void addRecord(Object target, DisposerRecord rec) {
        // no-op
    }

    public static void addReference(Object ref, Object target) {
        // no-op
    }

    public static void addObjectRecord(Object obj, Object rec) {
        // no-op
    }
}
