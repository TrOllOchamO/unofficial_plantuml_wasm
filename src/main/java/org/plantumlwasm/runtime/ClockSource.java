// PROVENANCE: home-grown code. Category: GLUE.
/*
 * Shared clock pin, consumed by every PlantUML site that reads the system
 * clock after the build-time ASM rewrite performed by
 * patches/plantuml/PatchClockCalls. The patcher walks every class of the
 * PlantUML jar and redirects six entry points:
 *
 *   System.currentTimeMillis()
 *   LocalDate.now()  /  LocalDate.now(ZoneId)
 *   LocalDateTime.now()  /  LocalDateTime.now(ZoneId)
 *   Instant.now()
 *   new java.util.Date()  (no-argument ctor)
 *
 * Each redirected site reads `nowMs` when it has been configured; by
 * default `nowMs == 0L` => we fall back to the real JDK calls, so an
 * unconfigured JVM stays byte-identical to upstream. The wasm (TeaVM-WASI)
 * and the JDK CLI (GenRefs.java's PlantumlFontWrapper) go through the SAME
 * surface - the wasm calls configure() from WasmEntry.render(now:) and the
 * CLI from a `-Dplantuml.now=YYYY-MM-DD` system property.
 *
 * Why pin ALL clock sites rather than only the semantically obvious ones
 * (%now, %date, Gantt's `today` line): any wall-clock read can leak into
 * the rendered SVG through unaudited paths (PngIOMetadata timestamps,
 * cache decoration, future easter-egg PSystems). Pinning narrowly invites
 * a slow trickle of "yet another non-deterministic corpus entry" bugs.
 * Pinning broadly makes the wasm<->CLI contract trivial: both sides see
 * the same pinned instant, wherever the clock leaked from. Non-semantic
 * sites (Log timestamps, compile-duration metrics) become deterministic
 * "0 ms" strings on stderr that the SVG never sees - no observable
 * behavior change.
 *
 * Thread safety: `synchronized` is enough because PlantUML runs
 * single-threaded per render in both pipelines.
 *
 * Self-exclusion: this class is itself excluded from the patcher's
 * rewrite set (see PatchClockCalls.SKIP_CLASSES) - otherwise the
 * `System.currentTimeMillis()` fallback call below would recurse onto
 * itself.
 *
 * Category: GLUE (runtime). Sister of SeedSource on the reference side;
 * here our project has no SeedSource (yet), ClockSource is standalone.
 */
package org.plantumlwasm.runtime;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;

public final class ClockSource {

    /*
     * 0L is the sentinel for "not configured, use the real clock". Chosen
     * over a boolean flag + separate timestamp so a single volatile read
     * suffices on the hot path (every %now / %date / todayUtcAtMidnight
     * invocation touches it).
     */
    private static volatile long nowMs = 0L;

    private ClockSource() {}

    public static long currentTimeMillis() {
        return nowMs != 0L ? nowMs : System.currentTimeMillis();
    }

    /*
     * No-argument variants: upstream's `LocalDate.now()` (and friends) use
     * `Clock.systemDefaultZone()` internally. When pinned, we interpret
     * `nowMs` against UTC - consistent with the rest of PlantUML
     * (UTC-centric for the `today` semantics: TimePoint.todayUtcAtMidnight,
     * the committed pin tests/.test_date), and with the wasm runtime which
     * has no notion of a "system" timezone.
     */
    public static LocalDate localDate() {
        if (nowMs != 0L) {
            return Instant.ofEpochMilli(nowMs).atZone(ZoneOffset.UTC).toLocalDate();
        }
        return LocalDate.now();
    }

    public static LocalDateTime localDateTime() {
        if (nowMs != 0L) {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneOffset.UTC);
        }
        return LocalDateTime.now();
    }

    /*
     * Zone-argument variants: the `zone` parameter survives intact from the
     * original `LocalDate.now(ZoneId)` call site - we only route the clock
     * read, not the zone. Not configured: `LocalDate.now(zone)` verbatim;
     * configured: we interpret nowMs as a UTC epoch milli and shift it into
     * the requested zone.
     */
    public static LocalDate localDate(ZoneId zone) {
        if (nowMs != 0L) {
            return Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
        }
        return LocalDate.now(zone);
    }

    public static LocalDateTime localDateTime(ZoneId zone) {
        if (nowMs != 0L) {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone);
        }
        return LocalDateTime.now(zone);
    }

    public static Instant instant() {
        if (nowMs != 0L) {
            return Instant.ofEpochMilli(nowMs);
        }
        return Instant.now();
    }

    /*
     * Replaces the no-argument `new java.util.Date()` pattern (NEW + DUP +
     * INVOKESPECIAL <init>()V). The patcher removes those three
     * instructions and emits a single INVOKESTATIC to this method - the
     * returned Date lands on the stack exactly like the original pattern.
     */
    public static Date date() {
        return new Date(nowMs != 0L ? nowMs : System.currentTimeMillis());
    }

    /*
     * Pins the clock to `ms` (UTC milliseconds since epoch). Called by
     * PlantumlFontWrapper after parsing `-Dplantuml.now=YYYY-MM-DD` on the
     * CLI side, and by WasmEntry.render() on the wasm side. `ms == 0L` is
     * treated as "unconfigure" because of the sentinel.
     */
    public static synchronized void configure(long ms) {
        nowMs = ms;
    }

    public static synchronized void reset() {
        nowMs = 0L;
    }
}
