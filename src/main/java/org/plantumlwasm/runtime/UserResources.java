// PROVENANCE: reused from src/main/java/com/example/plantuml/runtime/UserResources.java,
// renamed org.plantumlwasm.runtime.UserResources. Category: GLUE (runtime).
//
// Container of the host-provided render resources (the ABI's `images` /
// `themes` / `includes` blobs). The wire format (name->bytes keymap) is
// shared with examples/typst/lib.typ (_encode-keymap):
// [count u32 LE] ( [klen u32 LE][utf-8 key][vlen u32 LE][bytes] )xcount.
//
// Volatile static maps populated by parseKeymap from WasmEntry.render and
// consulted by the shadows: IMAGES (`<img:KEY>` -> bytes, AtomImg shadow,
// gated feature.embed.images); THEMES (theme name -> .puml bytes, ThemeUtils
// shadow); INCLUDES (include path -> bytes, EaterInclude + PathSystem
// shadows). Emptied between renders (wasm memory reused by Typst).
package org.plantumlwasm.runtime;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public final class UserResources {

    public static volatile Map<String, byte[]> IMAGES = Collections.emptyMap();
    public static volatile Map<String, byte[]> THEMES = Collections.emptyMap();
    public static volatile Map<String, byte[]> INCLUDES = Collections.emptyMap();

    // Guards: a buggy/malicious host could write huge length prefixes.
    // These caps are far above any plausible bundle (100k keymap entries is
    // already absurd); they protect against panic/OOM on malformed input,
    // they are not a correctness boundary.
    private static final int MAX_KEYMAP_COUNT = 100_000;

    private UserResources() {}

    public static void reset() {
        IMAGES = Collections.emptyMap();
        THEMES = Collections.emptyMap();
        INCLUDES = Collections.emptyMap();
    }

    /** Target of the `~importexists` swap (PatchTeaVmGuards) in
     *  TContext.executeImport ONLY: on the CLI, `!import <path>` succeeds
     *  SILENTLY if the file exists (addImportFile = upstream no-op 1.2026.6).
     *  The import is resolved against the cwd by FileSystem, so the SFile's
     *  path is prefixed; we match the `resources:` KEY as written as a path
     *  suffix ("lib.zip" within "<cwd>/lib.zip"). Swap LOCAL to
     *  executeImport: a global exists() broke the theme cases (paths started
     *  existing for other resolvers). */
    public static boolean importExists(net.sourceforge.plantuml.security.SFile file) {
        if (file.exists())
            return true;
        final Map<String, byte[]> inc = INCLUDES;
        if (inc.isEmpty())
            return false;
        final String path = file.toString().replace('\\', '/');
        for (String key : inc.keySet()) {
            final String k = key.replace('\\', '/');
            if (path.equals(k) || path.endsWith("/" + k))
                return true;
        }
        return false;
    }

    /*
     * Parses a keymap blob:
     *   [count: u32 LE]
     *   ( [klen: u32 LE][utf-8 key] [vlen: u32 LE][bytes] ) x count
     *
     * Empty blob -> empty map. Any structural problem (truncated blob, count
     * above the cap, overflowing length prefix) throws a RuntimeException -
     * render() catches it and hands it back as an error message (return code
     * 1) rather than a wasm panic.
     */
    public static Map<String, byte[]> parseKeymap(byte[] blob) {
        if (blob == null || blob.length == 0) return Collections.emptyMap();
        if (blob.length < 4) throw new RuntimeException("keymap blob too short (" + blob.length + " bytes)");
        int pos = 0;
        int count = readU32LE(blob, pos); pos += 4;
        if (count < 0 || count > MAX_KEYMAP_COUNT) {
            throw new RuntimeException("keymap count out of range: " + count);
        }
        Map<String, byte[]> result = new HashMap<>(Math.max(8, count * 2));
        for (int i = 0; i < count; i++) {
            if (pos + 4 > blob.length) {
                throw new RuntimeException("keymap truncated at klen #" + i);
            }
            int klen = readU32LE(blob, pos); pos += 4;
            // Subtraction-form comparison (klen > blob.length - pos) to avoid
            // the int overflow of `pos + klen` that would bypass the guard.
            if (klen < 0 || klen > blob.length - pos) {
                throw new RuntimeException("keymap key #" + i + " length out of bounds (" + klen + ")");
            }
            String key = new String(blob, pos, klen, StandardCharsets.UTF_8);
            pos += klen;

            if (pos + 4 > blob.length) {
                throw new RuntimeException("keymap truncated at vlen #" + i);
            }
            int vlen = readU32LE(blob, pos); pos += 4;
            if (vlen < 0 || vlen > blob.length - pos) {
                throw new RuntimeException("keymap value #" + i + " length out of bounds (" + vlen + ")");
            }
            byte[] val = new byte[vlen];
            System.arraycopy(blob, pos, val, 0, vlen);
            pos += vlen;

            result.put(key, val);
        }
        return result;
    }

    /*
     * Parses the fontlist blob: [count u32 LE] ( [vlen u32 LE][TTF bytes] )xcount.
     * Empty blob / count 0 -> null (FontMetricsEmbed.applyUserFonts(null) = reset).
     * Malformed -> RuntimeException (an error message, return code 1, from render()).
     */
    public static java.util.List<byte[]> parseFontList(byte[] blob) {
        if (blob == null || blob.length == 0) return null;
        if (blob.length < 4) throw new RuntimeException("fontlist blob too short (" + blob.length + " bytes)");
        int pos = 0;
        int count = readU32LE(blob, pos); pos += 4;
        if (count == 0) return null;
        if (count < 0 || count > MAX_KEYMAP_COUNT)
            throw new RuntimeException("fontlist count out of range: " + count);
        java.util.List<byte[]> out = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (pos + 4 > blob.length)
                throw new RuntimeException("fontlist truncated at vlen #" + i);
            int vlen = readU32LE(blob, pos); pos += 4;
            if (vlen < 0 || vlen > blob.length - pos)
                throw new RuntimeException("fontlist entry #" + i + " length out of bounds (" + vlen + ")");
            byte[] val = new byte[vlen];
            System.arraycopy(blob, pos, val, 0, vlen);
            pos += vlen;
            out.add(val);
        }
        return out;
    }

    /*
     * Parses the seeds blob: [count u32 LE] ( [seed i64 LE] )xcount.
     * count == 0 (or empty blob) -> null -> SeedSource.configure(null) is a
     * no-op (default rotation kept, the host does not have to know it).
     */
    public static long[] parseSeeds(byte[] blob) {
        if (blob == null || blob.length == 0) return null;
        if (blob.length < 4) throw new RuntimeException("seeds blob too short (" + blob.length + " bytes)");
        int count = readU32LE(blob, 0);
        if (count == 0) return null;
        if (count < 0 || count > MAX_KEYMAP_COUNT)
            throw new RuntimeException("seeds count out of range: " + count);
        if (4 + 8L * count > blob.length)
            throw new RuntimeException("seeds blob truncated (" + count + " seeds, " + blob.length + " bytes)");
        long[] out = new long[count];
        for (int i = 0; i < count; i++) {
            int p = 4 + 8 * i;
            long lo = readU32LE(blob, p) & 0xffffffffL;
            long hi = readU32LE(blob, p + 4) & 0xffffffffL;
            out[i] = (hi << 32) | lo;
        }
        return out;
    }

    private static int readU32LE(byte[] buf, int pos) {
        return  (buf[pos]     & 0xff)
             | ((buf[pos + 1] & 0xff) << 8)
             | ((buf[pos + 2] & 0xff) << 16)
             | ((buf[pos + 3] & 0xff) << 24);
    }
}
