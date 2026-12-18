// PROVENANCE: our own code. Category: GLUE.
package org.plantumlwasm.runtime;

/**
 * No-op landing site for the CLI action references that PatchCliWasm redirects
 * out of {@code net.sourceforge.plantuml.cli.CliFlag} (clipboard/Swing, stats,
 * stdout listings): those actions are CLI-process side effects with no meaning
 * for an in-memory render, and their original targets do not link under WASI.
 * Overloads mirror the original descriptors verbatim.
 */
public final class CliActionStubs {

    private CliActionStubs() {}

    public static void noop() {}

    public static void noop(boolean ignored) {}
}
