// PROVENANCE: adapted (reduced) from the reference project's font wrapper.
// Category: HARNESS (test-only, never embedded in the wasm).
//
// Wrapper that explicitly registers the DejaVu faces via
// Font.createFont + GraphicsEnvironment.registerFont BEFORE delegating to
// net.sourceforge.plantuml.Run.main(). Goal: the JDK only "sees" the fonts
// we register, so no auto-discovery of system TTFs (which would reorder
// the composite-font chains and skew the metrics). Above all: registering
// the REAL Bold / Oblique / BoldOblique faces prevents the JDK from
// SYNTHESIZING bold (which widens advances by about 7.5%), which the wasm
// does not do.
//
// Clock pin (gantt / %now / %date): reads `-Dplantuml.now=YYYY-MM-DD`
// and calls ClockSource.configure(ms). On the CLI side, the PatchClockCalls
// overlay (see GenRefs.java) rewrote the jar classes to call ClockSource;
// this configure() pins them all, byte parity with the wasm. Empty/absent
// -> ClockSource keeps its 0L sentinel -> falls back to the real JDK clock.
//
// Seed pin (%random / PSystemError pixel / SudokuDLX): reads
// `-Dplantuml.tim.random.seeds=...` and configures SeedSource; the
// PatchRandomCalls overlay (see GenRefs.java) rewrote the jar's
// `new Random()` to SeedSource.next(), byte parity with the wasm's
// random-seeds argument.
//
// Usage:
//   java -cp PlantumlFontWrapper_dir:plantuml.jar PlantumlFontWrapper \
//       --font tests/fonts/DejaVuSans.ttf \
//       --font tests/fonts/DejaVuSans-Bold.ttf \
//       ... -tsvg -pipe < in.puml > out.svg

import java.awt.Font;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.CacheRequest;
import java.net.CacheResponse;
import java.net.ResponseCache;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class PlantumlFontWrapper {

    public static void main(String[] args) throws Exception {
        final GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        final List<String> remaining = new ArrayList<>();

        int i = 0;
        while (i < args.length) {
            if ("--font".equals(args[i]) && i + 1 < args.length) {
                final String path = args[i + 1];
                try {
                    final Font font = Font.createFont(Font.TRUETYPE_FONT, new File(path));
                    final boolean ok = ge.registerFont(font);
                    if (!ok) {
                        System.err.println("[font-wrapper] note: " + path
                                + " already registered (family=" + font.getFamily() + ")");
                    }
                } catch (Exception e) {
                    System.err.println("[font-wrapper] failed to load " + path + " : " + e);
                    throw e;
                }
                i += 2;
            } else {
                remaining.add(args[i]);
                i++;
            }
        }

        // Pins the JVM clock seen by every wall-clock site of the jar (via
        // the PatchClockCalls overlay on the classpath) to the committed
        // tests/.test_date pin. SAME three ISO formats as the wasm's
        // parseIsoToMs (Instant `...Z`, LocalDateTime, LocalDate midnight
        // UTC) so time-sensitive cases pin the same epoch on both sides.
        // An invalid format throws at startup (loud failure rather than a
        // free-running clock). Empty/absent -> ClockSource keeps 0L.
        final String nowProp = System.getProperty("plantuml.now");
        if (nowProp != null && !nowProp.isEmpty()) {
            org.plantumlwasm.runtime.ClockSource.configure(parseIsoToMs(nowProp));
        }

        // Seed pin: configures SeedSource from
        // -Dplantuml.tim.random.seeds=42,420,... (parity with render-puml's
        // random-seeds argument). The PatchRandomCalls overlay (see
        // GenRefs.java) rewrote the jar's `new Random()` to
        // SeedSource.next(). Empty/absent -> default rotation (same as wasm).
        final String seedsProp = System.getProperty("plantuml.tim.random.seeds");
        if (seedsProp != null && !seedsProp.trim().isEmpty()) {
            final String[] parts = seedsProp.split(",");
            final long[] seeds = new long[parts.length];
            for (int k = 0; k < parts.length; k++) seeds[k] = Long.parseLong(parts[k].trim());
            org.plantumlwasm.runtime.SeedSource.configure(seeds);
        }

        // Deterministic <img:URL> for the pinned corpus cases: the diagram
        // sources reference plantuml.com images, whose live endpoint is flaky
        // (intermittent fetch failure) and whose content drifts, which made
        // these refs non-reproducible. We serve the COMMITTED assets for those
        // exact URLs through a ResponseCache, so the CLI fetch is answered
        // offline with the SAME bytes the wasm embeds (via render-puml's
        // resources map) WITHOUT touching the source text (the compressed
        // <?plantuml-src?> the SVG carries must stay byte-identical). Drift vs
        // upstream is tracked out-of-band by tests/CheckAssets.java.
        installPinnedImageCache();

        net.sourceforge.plantuml.Run.main(remaining.toArray(new String[0]));
    }

    /** URL -> committed asset for the corpus's remote-image cases. */
    static final Map<String, Path> PINNED_IMAGES = Map.of(
            "https://plantuml.com/logo3.png",       Path.of("tests/assets/std/logo3.png"),
            "https://plantuml.com/sourceforge.jpg", Path.of("tests/assets/std/sourceforge.png"));

    static void installPinnedImageCache() {
        ResponseCache.setDefault(new ResponseCache() {
            @Override public CacheResponse get(URI uri, String method,
                    Map<String, java.util.List<String>> headers) {
                Path local = PINNED_IMAGES.get(uri.toString());
                if (local == null || !Files.exists(local)) return null;
                final byte[] body;
                try { body = Files.readAllBytes(local); }
                catch (Exception e) { return null; }
                return new CacheResponse() {
                    @Override public InputStream getBody() { return new ByteArrayInputStream(body); }
                    @Override public Map<String, java.util.List<String>> getHeaders() {
                        Map<String, java.util.List<String>> h = new LinkedHashMap<>();
                        // The null key carries the status line (JDK HTTP handler convention).
                        h.put(null, Collections.singletonList("HTTP/1.1 200 OK"));
                        h.put("content-length", Collections.singletonList(String.valueOf(body.length)));
                        return h;
                    }
                };
            }
            @Override public CacheRequest put(URI uri, java.net.URLConnection conn) { return null; }
        });
    }

    /** Mirror of WasmEntry.parseIsoToMs (Instant, LocalDateTime UTC, LocalDate
     *  midnight UTC), so both sides accept the same date pin spellings. An
     *  unparseable value throws (loud failure). */
    static long parseIsoToMs(String s) {
        try {
            return java.time.Instant.parse(s).toEpochMilli();
        } catch (Exception ignore) { /* fall through */ }
        try {
            java.time.LocalDateTime dt = java.time.LocalDateTime.parse(s);
            long sec = dt.toEpochSecond(java.time.ZoneOffset.UTC);
            return sec * 1000L + dt.getNano() / 1_000_000L;
        } catch (Exception ignore) { /* fall through */ }
        return java.time.LocalDate.parse(s)
                .atStartOfDay(java.time.ZoneOffset.UTC)
                .toInstant().toEpochMilli();
    }
}
