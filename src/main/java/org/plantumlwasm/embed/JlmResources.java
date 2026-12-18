// PROVENANCE: home-grown glue (jar resource resolution for jlatexmath).
// Category: GLUE.
/*
 * Replacement of Class.getResourceAsStream for the org/scilab/** classes
 * (wired by the PatchJlmResources ASM pass): reproduces the JDK's
 * resolution (path relative to the class's package, absolute "/" stripped)
 * and serves the VERBATIM bytes embedded by JlmDataGenerator. Returns null
 * for an unknown resource, like the classpath (the jlatexmath parsers then
 * throw the same XMLResourceParseException as on a truncated jar).
 */
package org.plantumlwasm.embed;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

public final class JlmResources {

    private JlmResources() {}

    public static InputStream getResourceAsStream(Class<?> cls, String name) {
        if (name == null) return null;
        String path;
        if (name.startsWith("/")) {
            path = name.substring(1);
        } else {
            final String cn = cls.getName();
            final int dot = cn.lastIndexOf('.');
            path = dot < 0 ? name : cn.substring(0, dot).replace('.', '/') + '/' + name;
        }
        final byte[] b = JlmData.get(path);
        return b == null ? null : new JlmStream(b, path);
    }

    /** Stream carrying its jar path: the XmlDomBuilder.parse shim uses it to
     *  serve the DOM PRE-BAKED at build time (JlmData's "<path>.dom" entry)
     *  instead of parsing XML at runtime (nonexistent under WASI). */
    public static final class JlmStream extends ByteArrayInputStream {
        public final String path;
        JlmStream(byte[] b, String path) {
            super(b);
            this.path = path;
        }
    }
}
