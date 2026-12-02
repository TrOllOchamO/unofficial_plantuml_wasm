// PROVENANCE: our own code. Category: GLUE.
package org.plantumlwasm.runtime;

/**
 * Resolution of the -config and -I flags (and of the
 * PLANTUML_DEFAULT_CONFIG_FILENAME variable, same upstream funnel) against
 * the resources: dict. PatchCliWasm delegates the bodies of
 * CliOptions.addInConfig(String) and initInclude(String) here, with the
 * `config` line list made public.
 *
 * Semantics mirror upstream: a plain path reads one entry (missing entry =
 * loud error, like the CLI's FileNotFoundException); a wildcard pattern
 * expands over the dict keys with the SAME rules as FileGroup.toRegexp
 * (`?` = one char but '/', `*` = any chars but '/', `**` = any chars,
 * `/**{@literal /}` = one or more path levels; backslashes normalized to '/'),
 * matches SORTED like upstream (Collections.sort on the expanded list), and
 * an empty expansion is silent, also like upstream. Each entry's bytes are
 * split into lines the way BufferedReader.readLine does (\n, \r\n or \r,
 * terminator dropped, no phantom empty last line) and appended to the config
 * line list.
 */
public final class CliConfigFiles {

    private CliConfigFiles() {}

    public static void initInclude(net.sourceforge.plantuml.cli.CliOptions cli, String nameOrPattern) {
        if (nameOrPattern == null || nameOrPattern.isEmpty())
            return;
        addInConfig(cli, nameOrPattern);
    }

    public static void addInConfig(net.sourceforge.plantuml.cli.CliOptions cli, String nameOrPattern) {
        if (nameOrPattern == null || nameOrPattern.isEmpty())
            return;
        final java.util.Map<String, byte[]> res = UserResources.INCLUDES;
        if (nameOrPattern.indexOf('*') >= 0 || nameOrPattern.indexOf('?') >= 0) {
            final String regex = toRegexp(nameOrPattern);
            final java.util.List<String> matched = new java.util.ArrayList<>();
            for (String k : res.keySet())
                if (k.replace('\\', '/').matches(regex))
                    matched.add(k);
            java.util.Collections.sort(matched);
            for (String k : matched)
                addLines(cli, res.get(k));
            return;
        }
        final byte[] data = res.get(nameOrPattern);
        if (data == null)
            throw new RuntimeException("config file '" + nameOrPattern
                    + "' not found: provide its bytes under this key in the resources: argument");
        addLines(cli, data);
    }

    /** The SAME replacement chain as upstream FileGroup.toRegexp. */
    static String toRegexp(String pattern) {
        return pattern.replace("\\", "/")
                .replace(".", "\\.")
                .replace("?", "[^/]")
                .replace("/**/", "(/|/.{0,}/)")
                .replace("**", ".{0,}")
                .replace("*", "[^/]{0,}");
    }

    private static void addLines(net.sourceforge.plantuml.cli.CliOptions cli, byte[] data) {
        final String text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        int start = 0;
        final int n = text.length();
        while (start < n) {
            int i = start;
            while (i < n && text.charAt(i) != '\n' && text.charAt(i) != '\r')
                i++;
            cli.config.add(text.substring(start, i));
            if (i < n && text.charAt(i) == '\r' && i + 1 < n && text.charAt(i + 1) == '\n')
                i++;
            start = i + 1;
        }
    }
}
