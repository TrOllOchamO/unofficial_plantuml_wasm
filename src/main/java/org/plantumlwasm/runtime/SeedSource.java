// PROVENANCE: reused from src/main/java/com/example/plantuml/runtime/SeedSource.java,
// renamed org.plantumlwasm.runtime.SeedSource. Category: GLUE (runtime).
//
// SHARED Random factory consumed by every `new Random()` site after the
// build's ASM rewrite (patches/plantuml/PatchRandomCalls). Both halves of the
// byte-identical contract depend on it:
//   - wasm: StripPlantumlDriver applies PatchRandomCalls --in-place to the
//     patched jar -> seedless `new Random()` become SeedSource.next().
//   - CLI (tests/GenRefs.java + ApiByteCases): the SAME patcher in --overlay
//     mode writes the rewritten .class files into build-tools/cli-overlay/
//     (prefixed to the classpath); the wrapper configures SeedSource from
//     -Dplantuml.tim.random.seeds.
//
// Why a ROTATION and not a single seed: PlantUML may instantiate several
// seedless Randoms per render (%random -> RandomFunction, PSystemError's
// pixel cache-busting -> ImageBuilder, SudokuDLX without !seed). A single
// seed would give the SAME sequence to every site; the rotation keeps each
// site distinct while staying reproducible wasm <-> CLI.
//
// The default array (10 spread-out odd numbers, no zero - a bad seed for
// java.util.Random) serves when neither the typst host (random-seeds arg)
// nor -Dplantuml.tim.random.seeds configures. configure() resets the
// counter; reset() is called at the head of each render (wasm memory
// reused).

package org.plantumlwasm.runtime;

import java.util.Random;

public final class SeedSource {

    // MIRROR: examples/typst/lib.typ exposes this same rotation as the visible
    // default of the `random-seeds` argument (self-documenting signature).
    // Any change HERE must be reflected THERE - the `seeds-default` API case
    // (ApiByteCases) fails if the two lists diverge.
    private static volatile long[] seeds = {
            42L, 420L, 69L, 7919L, 31337L,
            1729L, 8675309L, 271828L, 314159L, 999983L
    };

    private static int counter = 0;

    private SeedSource() {}

    /** Next Random of the rotation; each call advances the counter. */
    public static synchronized Random next() {
        long s = seeds[((counter % seeds.length) + seeds.length) % seeds.length];
        counter++;
        return new Random(s);
    }

    /** Replaces the rotation and resets the counter. null / empty -> default
     *  rotation unchanged (the host does not need to know it). */
    public static synchronized void configure(long[] s) {
        if (s == null || s.length == 0) return;
        seeds = s.clone();
        counter = 0;
    }

    /** Resets the counter without touching the rotation - called at the head
     *  of each render so two consecutive renders in the same wasm process
     *  start at counter=0 (parity with a one-shot CLI). */
    public static synchronized void reset() {
        counter = 0;
    }
}
