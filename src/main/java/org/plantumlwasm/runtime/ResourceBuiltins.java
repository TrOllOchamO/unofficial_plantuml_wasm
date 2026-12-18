// PROVENANCE: our own code. Category: GLUE.
package org.plantumlwasm.runtime;

/**
 * Resolution of the outside-world preprocessor builtins against the
 * resources: dict. PatchResourceBuiltins delegates here the bodies of
 * LoadJson.loadJsonData and FileExists.executeReturnFunction, whose upstream
 * implementations read the filesystem (dead under WASI, they silently fell
 * back to the %load_json default / false while the CLI reads the file).
 *
 * loadJsonData mirrors the upstream branch order: the stdlib leg first
 * (verbatim call), then the reference served from resources, then the URL
 * leg (upstream call; without network it yields null, like a CLI offline).
 * The filesystem leg is not reproduced: the dict IS the filesystem. A null
 * return lets the caller apply the optional %load_json default, like
 * upstream.
 */
public final class ResourceBuiltins {

    private ResourceBuiltins() {}

    public static net.sourceforge.plantuml.json.JsonValue loadJsonData(String name, String charset)
            throws java.io.UnsupportedEncodingException {
        if (name.startsWith("<") && name.endsWith(">"))
            return net.sourceforge.plantuml.preproc.Stdlib.getJsonResource(
                    name.substring(1, name.length() - 1));
        byte[] bytes = UserResources.INCLUDES.get(name);
        if (bytes == null && (name.startsWith("http://") || name.startsWith("https://"))) {
            final net.sourceforge.plantuml.security.SURL url =
                    net.sourceforge.plantuml.security.SURL.create(name);
            if (url != null)
                bytes = url.getBytes();
        }
        if (bytes == null)
            return null;
        return net.sourceforge.plantuml.json.Json.parse(new String(bytes, charset));
    }

    /** %file_exists: the resources dict plays the working directory. */
    public static net.sourceforge.plantuml.tim.expression.TValue fileExists(
            java.util.List<net.sourceforge.plantuml.tim.expression.TValue> values) {
        final String name = values.get(0).toString();
        return net.sourceforge.plantuml.tim.expression.TValue.fromBoolean(
                UserResources.INCLUDES.containsKey(name));
    }
}
