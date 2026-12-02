// PROVENANCE: our own code. Category: GLUE.
package org.plantumlwasm.runtime;

/**
 * Per-render environment map backing the `env:` argument of render-puml.
 * PatchEnvCalls rewrites every {@code System.getenv} call site of the
 * PlantUML jar to land here, so the upstream read paths (the {@code %getenv}
 * builtin, {@code SecurityUtils.getenv} and its property-first fallback,
 * {@code GraphvizUtils.getenvImageLimit}) see the host-provided variables
 * exactly where the CLI sees the process environment. Configured (and reset:
 * empty map) by WasmEntry on EVERY render, so nothing leaks between renders
 * in the reused wasm memory.
 */
public final class EnvSource {

    private EnvSource() {}

    private static volatile java.util.Map<String, String> ENV = null;
    private static volatile boolean EXPLICIT_PROFILE = false;

    public static void configure(java.util.Map<String, String> env) {
        ENV = (env == null || env.isEmpty()) ? null : env;
        EXPLICIT_PROFILE = env != null && env.containsKey("PLANTUML_SECURITY_PROFILE");
    }

    /**
     * Gate consulted by the %getenv builtin in place of
     * SecurityProfile.canWeReadThisEnvironmentVariable (rewired by
     * PatchEnvCalls). The upstream rule protects a real machine's environment
     * from untrusted diagrams; here every variable was handed over by the
     * caller, so host-provided names are always readable. Setting
     * PLANTUML_SECURITY_PROFILE explicitly in the env: dict restores the
     * verbatim upstream gate (INTERNET hides non-plantuml names again, etc.).
     * The upstream default profile stays untouched for everything else
     * (links, URLs, embedded diagrams), which the corpus proved
     * render-sensitive.
     */
    public static boolean canRead(net.sourceforge.plantuml.security.SecurityProfile profile,
            String name) {
        if (EXPLICIT_PROFILE)
            return profile.canWeReadThisEnvironmentVariable(name);
        return true;
    }

    public static boolean has(String name) {
        final java.util.Map<String, String> e = ENV;
        return e != null && e.containsKey(name);
    }

    public static String getenv(String name) {
        final java.util.Map<String, String> e = ENV;
        return e == null ? null : e.get(name);
    }

    public static java.util.Map<String, String> getenvMap() {
        final java.util.Map<String, String> e = ENV;
        return e == null ? java.util.Collections.emptyMap()
                : java.util.Collections.unmodifiableMap(e);
    }
}
