// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/classes/sun/font/TrueTypeFont.java sha256:e338f6fc353727bd [nodiff: parts ported]
// UPSTREAM: openjdk/jdk25u@jdk-25.0.5-ga src/java.desktop/share/native/libfontmanager/freetypeScaler.c sha256:d9a3029ca65fee6c [nodiff: parts ported]
// PROVENANCE: home-grown code (sfntly metrics): the DejaVu Sans, Sans Mono and Serif faces, family resolution and serif routing (aligned with isSerifFamily). Category: GLUE.
/*
 * Font metrics via sfntly for the standalone wasm.
 *
 * Loads each embedded DejaVu face (Sans + Sans Mono, each in Regular /
 * Bold / Oblique / BoldOblique) lazily, parses the `head` / `hhea` /
 * `hmtx` / `cmap` / `kern` tables, and exposes advance-width +
 * ascent/descent lookups.
 *
 * v1.0 shipped a single face (Regular) and synthesised bold/italic, which
 * gave wrong widths for bold text (`title Demo` measured 41.6 px vs the
 * CLI's 45.3 px). v1.1 embedded the four real DejaVu Sans faces and selects
 * the face from the java.awt.Font style bits (BOLD=1, ITALIC=2) - matching
 * what the JDK does when PlantUML's CLI asks java.awt for a bold/italic
 * face. DejaVu ships a real Oblique face, so no oblique synthesis is needed.
 *
 * The four DejaVu Sans Mono faces are embedded and the FAMILY is resolved
 * too: PlantUML's monospace text (`<font:monospace>`, code
 * blocks, participant sub-titles, ...) reaches us as a java.awt.Font whose
 * family is "Monospaced" (UFontFactory.monospaced → FontStack("Monospaced")
 * → Font.decode("Monospaced")) or "Courier" (UFontFactory.courier). The CLI,
 * under our fontconfig pin, measures those with DejaVu Sans Mono (wider,
 * fixed advances). resolve(family, style) mirrors the reference's
 * isMonoFamily detection ("mono" / "courier" / "dialoginput") so monospace
 * text uses the Mono faces; everything else stays on Sans.
 *
 * The four DejaVu Serif faces are embedded and the serif FAMILY is routed
 * too: PlantUML's serif text reaches us as a java.awt.Font whose
 * family is "Serif" (UFontFactory.serif → build("Serif",…) → FontStack
 * ("Serif") → Font.decode("Serif"); decompiled from plantuml-mit-1.2026.2).
 * Gantt resource labels render with font-family="Serif"; the CLI, under our
 * fontconfig pin, measures them with DejaVu Serif (different advances than
 * Sans). resolve(family, style)/isSerifFamily mirror the reference
 * (FontMetricsEmbed.isSerifFamily): a family whose
 * lower-cased name contains "serif" but NOT "sans". The "sans" guard is
 * load-bearing: UFontFactory.sansSerif → build("SansSerif",…) reaches us as
 * family "SansSerif", which contains BOTH "sans" and "serif" - it must route
 * to Sans, not Serif. Test order is mono, then serif, then sans (default).
 *
 * Each font is bundled as base64 (DejaVuSans*Data) because TeaVM-WASI can't
 * load classpath resources (patched TClassLoader.getResourceAsStream
 * returns null).
 */
/*
 * Copyright (c) 2003, 2026, Oracle and/or its affiliates. All rights reserved.
 * Modifications Copyright (c) 2025, 2026, the plantuml-wasm contributors.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
package org.plantumlwasm.shim.font;

import java.io.IOException;

import com.google.typography.font.sfntly.Font;
import com.google.typography.font.sfntly.FontFactory;
import com.google.typography.font.sfntly.Tag;
import com.google.typography.font.sfntly.table.core.CMap;
import com.google.typography.font.sfntly.table.core.CMapTable;
import com.google.typography.font.sfntly.table.core.FontHeaderTable;
import com.google.typography.font.sfntly.table.core.HorizontalHeaderTable;
import com.google.typography.font.sfntly.table.core.HorizontalMetricsTable;
import com.google.typography.font.sfntly.table.core.NameTable;
import com.google.typography.font.sfntly.table.core.OS2Table;

import org.plantumlwasm.bridge.FreetypeBridge;
import org.plantumlwasm.config.BuildConfig;
import org.teavm.interop.Address;

public final class FontMetricsEmbed {

    /** java.awt.Font style bits. */
    public static final int BOLD = 1;
    public static final int ITALIC = 2;

    /** The faces we embed: 4 DejaVu Sans + 4 DejaVu Sans Mono + 4 DejaVu Serif.
     *  NB: DejaVu Serif uses -Italic faces (not -Oblique like Sans/Mono); we
     *  keep the OBLIQUE/_OBLIQUE naming convention for the enum slots for
     *  consistency with the existing Sans/Mono variants. */
    public enum Variant {
        REGULAR, BOLD, OBLIQUE, BOLD_OBLIQUE,
        MONO_REGULAR, MONO_BOLD, MONO_OBLIQUE, MONO_BOLD_OBLIQUE,
        SERIF_REGULAR, SERIF_BOLD, SERIF_OBLIQUE, SERIF_BOLD_OBLIQUE;
    }

    private static final FontMetricsEmbed[] VARIANTS =
            new FontMetricsEmbed[Variant.values().length];

    private final int unitsPerEm;
    private final int ascender;
    private final int descender;
    /** hhea advanceWidthMax (font units), for StrikeMetrics.maxAdvance. */
    private final int advanceWidthMax;
    /** TrueTypeFont.getStyleMetrics state, VERBATIM openjdk/jdk25u@
     *  jdk-25.0.5-ga sun/font/TrueTypeFont.java (lazy like upstream:
     *  computed at the first getStyleMetrics call). */
    private float stSize, stPos, ulSize, ulPos;
    /** hhea lineGap (the JDK's LineMetrics "leading"). */
    private final int lineGap;
    /** OpenType-CFF face (sfnt tag OTTO): metrics take the JDK fixed-point
     *  chain (see width/ascent), calibrated against Temurin LineMetrics. */
    private final boolean cff;
    private final HorizontalMetricsTable hmtx;
    private final CMap cmap;
    private final KerningTable kern;
    /** Raw TTF bytes - needed by the OUTLINE path (FreeType) of user faces;
     *  for built-in faces the FT slot reloads through loadBytes. */
    private final byte[] rawTtf;
    /** Built-in Variant (null for a user face). */
    private Variant variant;
    /** Outline cache key for a user face (unique per generation of the
     *  `fonts` arg - outlines of an old set are never reused). */
    private String userOutlineKey;
    /** Lazily assigned FreeType slot (user faces, >= USER_SLOT_BASE). */
    private int userFtSlot = -1;
    /** Lazy FreeType loading decoupled from slot assignment: a created face
     *  (registerCreatedFont) receives its slot at registration but only
     *  loads the TTF at the first need for outlines. */
    private boolean userFtLoaded;

    private FontMetricsEmbed(Font font, byte[] rawTtf) {
        FontHeaderTable head = font.getTable(Tag.head);
        HorizontalHeaderTable hhea = font.getTable(Tag.hhea);
        this.hmtx = font.getTable(Tag.hmtx);
        this.unitsPerEm = head.unitsPerEm();
        this.ascender = hhea.ascender();
        this.descender = hhea.descender();
        this.lineGap = hhea.lineGap();
        this.advanceWidthMax = hhea.advanceWidthMax();
        this.cff = rawTtf != null && rawTtf.length >= 4
                && rawTtf[0] == 'O' && rawTtf[1] == 'T' && rawTtf[2] == 'T' && rawTtf[3] == 'O';
        CMapTable cmapTable = font.getTable(Tag.cmap);
        CMap chosen = null;
        for (int[] pe : new int[][]{{3, 10}, {0, 4}, {3, 1}, {0, 3}}) {
            try {
                chosen = cmapTable.cmap(pe[0], pe[1]);
                if (chosen != null) break;
            } catch (Exception ignored) {
            }
        }
        if (chosen == null) {
            for (CMap c : cmapTable) {
                chosen = c;
                break;
            }
        }
        this.cmap = chosen;
        this.kern = KerningTable.parse(rawTtf);
        this.rawTtf = rawTtf;
    }

    // Each reference to a *Data class is guarded by a `static final`
    // BuildConfig flag (feature.fonts.default axis). TeaVM folds the
    // constant: if FONT_SANS (resp. FONT_MONO, FONT_SERIF) is false at build
    // time, those branches - and hence the DejaVuSans*Data (resp.
    // DejaVuSansMono*Data, DejaVuSerif*Data) classes, large base64 byte[] -
    // become unreachable and are removed from the wasm (real tree-shaking,
    // not masking). `fonts.default=none` => all three false => no font
    // byte[] at all.
    // *Data.bytes() returns the DECOMPRESSED TTF: the brotli decompression
    // is TRANSPARENT inside the generated accessor (on demand + cached). No
    // decode at the call site (see extension 4 - no possible omission).
    private static byte[] loadBytes(Variant v) {
        if (BuildConfig.FONT_SANS) {
            switch (v) {
                case REGULAR:      return DejaVuSansData.bytes();
                case BOLD:         return DejaVuSansBoldData.bytes();
                case OBLIQUE:      return DejaVuSansObliqueData.bytes();
                case BOLD_OBLIQUE: return DejaVuSansBoldObliqueData.bytes();
                default: break;
            }
        }
        if (BuildConfig.FONT_MONO) {
            switch (v) {
                case MONO_REGULAR:      return DejaVuSansMonoData.bytes();
                case MONO_BOLD:         return DejaVuSansMonoBoldData.bytes();
                case MONO_OBLIQUE:      return DejaVuSansMonoObliqueData.bytes();
                case MONO_BOLD_OBLIQUE: return DejaVuSansMonoBoldObliqueData.bytes();
                default: break;
            }
        }
        if (BuildConfig.FONT_SERIF) {
            switch (v) {
                case SERIF_REGULAR:      return DejaVuSerifData.bytes();
                case SERIF_BOLD:         return DejaVuSerifBoldData.bytes();
                case SERIF_OBLIQUE:      return DejaVuSerifItalicData.bytes();
                case SERIF_BOLD_OBLIQUE: return DejaVuSerifBoldItalicData.bytes();
                default: break;
            }
        }
        throw new IllegalStateException(
                "font face " + v + " not embedded (feature.fonts.default excludes its family)");
    }

    /** Lazily load and cache the requested face. */
    public static FontMetricsEmbed forVariant(Variant v) {
        FontMetricsEmbed m = VARIANTS[v.ordinal()];
        if (m == null) {
            try {
                byte[] ttf = loadBytes(v);
                Font[] fonts = FontFactory.getInstance().loadFonts(ttf);
                m = new FontMetricsEmbed(fonts[0], ttf);
                m.variant = v;
                VARIANTS[v.ordinal()] = m;
            } catch (IOException e) {
                throw new RuntimeException("failed to load DejaVu face " + v, e);
            }
        }
        return m;
    }

    /** Singleton using embedded DejaVu Sans Regular. */
    public static FontMetricsEmbed defaultFont() {
        return forVariant(Variant.REGULAR);
    }

    private static FontMetricsEmbed NOTO_EMOJI;

    /** "Noto Emoji" family (name ID 1 of the vendored TTF). */
    public static boolean isNotoEmojiFamily(String family) {
        if (family == null) return false;
        String f = family.toLowerCase(java.util.Locale.ROOT);
        return f.contains("noto emoji") || f.contains("noto-emoji");
    }

    /** Embedded Noto Emoji face (single-style Regular), lazily loaded.
     *  Backed by NotoEmojiData (res_NotoEmojiData module) - FONT_NOTO_EMOJI gate. */
    private static FontMetricsEmbed notoEmoji() {
        if (NOTO_EMOJI == null) {
            try {
                byte[] ttf = NotoEmojiData.bytes();
                Font[] fonts = FontFactory.getInstance().loadFonts(ttf);
                NOTO_EMOJI = new FontMetricsEmbed(fonts[0], ttf);
            } catch (IOException e) {
                throw new RuntimeException("failed to load Noto Emoji face", e);
            }
        }
        return NOTO_EMOJI;
    }


    /** Resolve a face from java.awt.Font style bits (BOLD=1, ITALIC=2),
     *  family defaulting to Sans. Kept for callers that have no family
     *  (e.g. the default font). */
    public static FontMetricsEmbed forStyle(int style) {
        return resolve(null, style);
    }

    /** Resolve a face from a font family name + java.awt.Font style bits
     *  (BOLD=1, ITALIC=2). Three families are embedded: DejaVu Sans (default),
     *  DejaVu Sans Mono and DejaVu Serif. The CLI, under our fontconfig pin,
     *  maps every proportional family to DejaVu Sans, every monospace family
     *  to DejaVu Sans Mono (wider, fixed advances), and every serif family to
     *  DejaVu Serif. We mirror that: PlantUML's monospace text reaches us with
     *  family "Monospaced"/"Courier" (UFontFactory.monospaced/courier), and
     *  its serif text with family "Serif" (UFontFactory.serif) - see
     *  resolveVariant + isMonoFamily/isSerifFamily, aligned with the
     *  reference's resolution. */
    public static FontMetricsEmbed resolve(String family, int style) {
        FontMetricsEmbed user = resolveUser(family, style);
        if (user != null) return user;
        FontMetricsEmbed created = resolveCreated(family, style);
        if (created != null) return created;
        // Embedded "Noto Emoji" family (feature.fonts.default axis, token
        // `noto-emoji`): the `<font:Noto Emoji>` markup (creole-021) measures
        // its emoji with this font, like the plantuml.com server.
        // Single-style (Regular). Static-final gate: OFF => NotoEmojiData
        // unreachable, tree-shaken.
        if (BuildConfig.FONT_NOTO_EMOJI && isNotoEmojiFamily(family)) return notoEmoji();
        // Logical class NOT embedded (feature.fonts.default excludes it):
        // USER faces carrying the pinned fontconfig's names play the role of
        // the embedded faces - a `fonts.default=none` build (0 font bytes)
        // becomes FULLY functional if the host provides DejaVu Sans / Sans
        // Mono / Serif through the `fonts` arg (CLI parity: tests/fonts.conf
        // maps SansSerif/Monospaced/Serif onto exactly those families).
        // Order mono -> serif -> sans, mirroring resolveVariant. The
        // static-final flags fold: an all-fonts build => dead branches
        // eliminated.
        if (isMonoFamily(family)) {
            if (!BuildConfig.FONT_MONO
                    && (user = resolveUser("dejavu sans mono", style)) != null) return user;
        } else if (isSerifFamily(family)) {
            if (!BuildConfig.FONT_SERIF
                    && (user = resolveUser("dejavu serif", style)) != null) return user;
        } else {
            if (!BuildConfig.FONT_SANS
                    && (user = resolveUser("dejavu sans", style)) != null) return user;
        }
        return forVariant(resolveVariant(family, style));
    }

    // --- USER fonts (render-puml's `fonts` arg) ------------------------------
    // METRICS path only (SfntlyFontStrike -> FontDesignMetrics -> SVG): the
    // raster/outline paths (PNG/EPS/circled-char, resolveVariant -> enum)
    // stay on the built-in faces (documented limitation, see lib.typ).

    /** User faces: family (lower-cased; name ID 1, like
     *  java.awt.Font.getFamily on the CLI side) -> 4 style slots
     *  [PLAIN, BOLD, ITALIC, BOLD|ITALIC]. Consulted by resolve() BEFORE the
     *  built-in heuristic - EXCEPT for the embedded families (CLI parity:
     *  GraphicsEnvironment.registerFont refuses an already registered
     *  family, the wrapper's face wins). */
    private static volatile java.util.Map<String, FontMetricsEmbed[]> USER_FACES =
            java.util.Collections.emptyMap();
    /** The user families as their fonts name them (USER_FACES keys are
     *  lower-cased), for GraphicsEnvironment.getAvailableFontFamilyNames:
     *  on the CLI a registered font is listed with the installed ones. */
    private static volatile java.util.List<String> USER_FAMILY_NAMES = java.util.List.of();

    /** (Re)installs the TTFs provided by the host for THIS render. Family +
     *  style auto-detected from the `name` (ID 1) and `OS/2` tables
     *  (fsSelection; head.macStyle fallback). First TTF of a given
     *  (family,style) wins (registerFont parity). Invalid TTF -> ignored.
     *  Empty/null list -> reset. Invalidates the downstream caches when the
     *  set changes (strikes + FontDesignMetrics' metricsCache through Font's
     *  epoch) - a complete no-op as long as the arg is never used (corpus
     *  path intact). */
    /** Fingerprint of the last applied TTF set: if the host passes the SAME
     *  bytes again (common case: a document with the same `fonts` arg on
     *  every render), faces/slots/caches are kept as they are - zero
     *  FreeType reloading (whose C shim does not free the previous buffer)
     *  and zero invalidation. */
    private static long lastUserFontsFingerprint = 0L;   // 0 = empty set
    /** Generation of the user font set (key of the outline caches). */
    private static int userFontsGeneration = 0;

    public static void applyUserFonts(java.util.List<byte[]> ttfs) {
        long fp = fingerprint(ttfs);
        if (fp == lastUserFontsFingerprint) return;       // same set (or empty->empty)
        lastUserFontsFingerprint = fp;
        userFontsGeneration++;
        nextUserFtSlot = USER_SLOT_BASE;
        if (ttfs == null || ttfs.isEmpty()) {
            USER_FACES = java.util.Collections.emptyMap();
            USER_FAMILY_NAMES = java.util.List.of();
        } else {
            java.util.Map<String, FontMetricsEmbed[]> map = new java.util.HashMap<>();
            java.util.List<String> names = new java.util.ArrayList<>();
            for (byte[] ttf : ttfs) {
                try {
                    Font font = FontFactory.getInstance().loadFonts(ttf)[0];
                    String family = familyName(font);
                    if (family == null || family.isEmpty()) continue;
                    String key = family.toLowerCase(java.util.Locale.ROOT);
                    if (isEmbeddedFamily(key)) continue;
                    FontMetricsEmbed[] slots = map.get(key);
                    if (slots == null) { slots = new FontMetricsEmbed[4]; map.put(key, slots); names.add(family); }
                    int s = styleBits(font);
                    if (slots[s] == null) {
                        FontMetricsEmbed face = new FontMetricsEmbed(font, ttf);
                        face.userOutlineKey = "user|" + key + "|" + s + "|g" + userFontsGeneration;
                        slots[s] = face;
                    }
                } catch (Throwable ignored) {
                    // Unreadable TTF -> ignored (the CLI likewise ignores a
                    // failed createFont/registerFont).
                }
            }
            USER_FACES = map;
            USER_FAMILY_NAMES = java.util.List.copyOf(names);
        }
        org.plantumlwasm.shim.java_awt.Font.bumpUserFontEpoch();
        org.plantumlwasm.shim.sun_font.SfntlyFontStrike.clearCache();
    }

    private static long fingerprint(java.util.List<byte[]> ttfs) {
        if (ttfs == null || ttfs.isEmpty()) return 0L;
        long h = 1125899906842597L;
        for (byte[] t : ttfs) {
            h = h * 31 + t.length;
            h = h * 31 + java.util.Arrays.hashCode(t);
        }
        return h == 0L ? 1L : h;
    }

    /** true if `family` matches an installed user family - used by
     *  SfntlyFontStrike for an EXACT cache key (the S/M/R collapse would
     *  merge the user family with a built-in one). */
    public static boolean hasUserFamily(String family) {
        return family != null && !USER_FACES.isEmpty()
                && USER_FACES.containsKey(family.toLowerCase(java.util.Locale.ROOT));
    }

    public static java.util.List<String> userFamilyNames() {
        return USER_FAMILY_NAMES;
    }

    private static FontMetricsEmbed resolveUser(String family, int style) {
        if (family == null) return null;
        final java.util.Map<String, FontMetricsEmbed[]> faces = USER_FACES;
        if (faces.isEmpty()) return null;
        FontMetricsEmbed[] slots = faces.get(family.toLowerCase(java.util.Locale.ROOT));
        if (slots == null) return null;
        final int s = style & (BOLD | ITALIC);
        if (slots[s] != null) return slots[s];
        // Missing style: deterministic fallback to the closest provided one,
        // WITHOUT synthesis (the CLI would synthesize bold/oblique ->
        // different metrics; for byte identity, provide EACH style the
        // diagram uses).
        for (int cand : new int[]{s ^ ITALIC, s ^ BOLD, s ^ (BOLD | ITALIC)})
            if (slots[cand] != null) return slots[cand];
        return null;
    }

    // --- CREATED faces (Font.createFont: jlatexmath's TeX TTFs) --------------
    // PERMANENT registry, distinct from user faces: on the CLI a
    // createFont+registerFont font stays installed for the whole JVM,
    // whereas the `fonts` arg is per-render (applyUserFonts resets slots and
    // map). Dedicated FreeType slots [96, 160) (= [USER_SLOT_MAX, MAX_FACES)
    // of the C shim), never recycled.
    private static final java.util.Map<String, FontMetricsEmbed[]> CREATED_FACES =
            new java.util.HashMap<>();
    private static final int CREATED_SLOT_BASE = 96;
    private static final int CREATED_SLOT_MAX = 160;   // = the C shim's MAX_FACES
    private static int nextCreatedFtSlot = CREATED_SLOT_BASE;

    /** Installs a font created by Font.createFont and returns its family
     *  name (name ID 1, like Font.getFamily on the CLI side), or null if the
     *  TTF is unreadable (the CLI throws FontFormatException, the jlatexmath
     *  caller converts it; path not exercised, the embedded TTFs are valid).
     *  First TTF of a given (family, style) wins; the same bytes are served
     *  to sfntly (metrics) and FreeType (outlines/raster), like a user
     *  face. */
    public static String registerCreatedFont(byte[] ttf) {
        try {
            Font font = FontFactory.getInstance().loadFonts(ttf)[0];
            String family = familyName(font);
            if (family == null || family.isEmpty()) return null;
            String key = family.toLowerCase(java.util.Locale.ROOT);
            FontMetricsEmbed[] slots = CREATED_FACES.get(key);
            if (slots == null) { slots = new FontMetricsEmbed[4]; CREATED_FACES.put(key, slots); }
            int s = styleBits(font);
            if (slots[s] == null) {
                if (nextCreatedFtSlot >= CREATED_SLOT_MAX)
                    throw new IllegalStateException("no free FreeType slot left for "
                            + "created fonts (" + (CREATED_SLOT_MAX - CREATED_SLOT_BASE) + " max)");
                FontMetricsEmbed face = new FontMetricsEmbed(font, ttf);
                face.userOutlineKey = "created|" + key + "|" + s;
                face.userFtSlot = nextCreatedFtSlot++;
                slots[s] = face;
            }
            return family;
        } catch (Throwable t) {
            return null;
        }
    }

    private static FontMetricsEmbed resolveCreated(String family, int style) {
        if (family == null || CREATED_FACES.isEmpty()) return null;
        FontMetricsEmbed[] slots = CREATED_FACES.get(family.toLowerCase(java.util.Locale.ROOT));
        if (slots == null) return null;
        final int s = style & (BOLD | ITALIC);
        if (slots[s] != null) return slots[s];
        for (int cand : new int[]{s ^ ITALIC, s ^ BOLD, s ^ (BOLD | ITALIC)})
            if (slots[cand] != null) return slots[cand];
        return null;
    }

    /** true if `family` matches a created font (Font.createFont), same role
     *  as hasUserFamily for the strikes' cache key. */
    public static boolean hasCreatedFamily(String family) {
        return family != null && !CREATED_FACES.isEmpty()
                && CREATED_FACES.containsKey(family.toLowerCase(java.util.Locale.ROOT));
    }

    /** The 3 embedded families (per the active feature.fonts.default axes):
     *  a user font of the same name is ignored, the built-in face wins. */
    private static boolean isEmbeddedFamily(String lowerFamily) {
        if (BuildConfig.FONT_SANS && lowerFamily.equals("dejavu sans")) return true;
        if (BuildConfig.FONT_MONO && lowerFamily.equals("dejavu sans mono")) return true;
        if (BuildConfig.FONT_SERIF && lowerFamily.equals("dejavu serif")) return true;
        return false;
    }

    /** Family name = `name` table ID 1 (Windows/Unicode en-US preference,
     *  like the CLI's AWT resolver; fallback: first ID 1 entry). */
    private static String familyName(Font font) {
        NameTable nt = font.getTable(Tag.name);
        if (nt == null) return null;
        String s = nt.name(3, 1, 0x0409, 1);
        if (s != null && !s.isEmpty()) return s;
        for (NameTable.NameEntry e : nt)
            if (e.nameId() == 1) {
                String n = e.name();
                if (n != null && !n.isEmpty()) return n;
            }
        return null;
    }

    /** Style bits of the FACE: OS/2 fsSelection (bit0=italic, bit5=bold);
     *  head.macStyle fallback (bit0=bold, bit1=italic). */
    private static int styleBits(Font font) {
        OS2Table os2 = font.getTable(Tag.OS_2);
        if (os2 != null) {
            int fs = os2.fsSelectionAsInt();
            return ((fs & 0x20) != 0 ? BOLD : 0) | ((fs & 0x01) != 0 ? ITALIC : 0);
        }
        FontHeaderTable head = font.getTable(Tag.head);
        int mac = head != null ? head.macStyleAsInt() : 0;
        return ((mac & 0x01) != 0 ? BOLD : 0) | ((mac & 0x02) != 0 ? ITALIC : 0);
    }

    /** Family-name → monospace detection, mirroring the reference
     *  (FontMetricsEmbed.isMonoFamily): any family whose
     *  lower-cased name contains "mono" or "courier", or equals
     *  "dialoginput" (java.awt's DialogInput logical monospace family). */
    public static boolean isMonoFamily(String family) {
        if (family == null) return false;
        String lower = family.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("mono")
                || lower.contains("courier")
                || lower.equals("dialoginput");
    }

    /** Family-name → serif detection, mirroring the reference
     *  (FontMetricsEmbed.isSerifFamily): any family whose
     *  lower-cased name contains "serif" but NOT "sans". The "sans" guard is
     *  load-bearing: UFontFactory.sansSerif reaches us as family "SansSerif",
     *  which contains both "sans" and "serif" and MUST stay on Sans. Mono is
     *  tested before serif in resolveVariant (a hypothetical "Serif Mono"
     *  would resolve to Mono, matching the reference's order). */
    public static boolean isSerifFamily(String family) {
        if (family == null) return false;
        String lower = family.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("sans")) return false;
        return lower.contains("serif");
    }

    /** FT x_scale (16.16 pixels-per-unit): FT_DivFix(size<<6, upem),
     *  truncated like FreeType. The whole CFF metric chain below reproduces
     *  the JDK's numbers (Temurin FreetypeFontScaler measured on
     *  NimbusSans-Regular.otf 14pt: per-glyph advance = round-half of
     *  units*x_scale/64 in 16.16 summed as float; ascent/descent/leading =
     *  units*x_scale/2^22 as float). For power-of-two upems (DejaVu 2048)
     *  the chain is EXACT and equals the double design formula used for TTF
     *  (which stays untouched, byte-proven). */
    private long xScale(double fontSize) {
        // FT_DivFix ROUNDS (verified at 13pt: 54525.952 -> 54526).
        return (Math.round(fontSize * 64) * 65536L + unitsPerEm / 2) / unitsPerEm;
    }

    /** StrikeMetrics.maxAdvance, VERBATIM chain of the reference CLI:
     *  freetypeScaler.c getFontMetricsNative reads
     *  face->size->metrics.max_advance, which FreeType's
     *  ft_recompute_scaled_metrics (GRID_FIT_METRICS on by default) sets to
     *  FT_PIX_ROUND(FT_MulFix(face->max_advance_width, x_scale)); the JDK
     *  then converts with FT26Dot6ToFloat. The oblique/bold modifiers are 0
     *  (real faces, no synthetic styling on our path). */
    public float maxAdvance(double fontSize) {
        long mulFix = (advanceWidthMax * xScale(fontSize) + 0x8000L) >> 16;  // FT_MulFix
        long pixRound = (mulFix + 32) & ~63L;                                // FT_PIX_ROUND
        return pixRound / 64f;                                               // FT26Dot6ToFloat
    }

    /** TrueTypeFont.getStyleMetrics VERBATIM (openjdk/jdk25u@jdk-25.0.5-ga):
     *  strikethrough from the OS/2 table (yStrikeoutSize/Position, signed
     *  shorts at byte offsets 26/28), underline from the post table
     *  (underlinePosition/Thickness at byte offsets 8/10), scaled by the
     *  head upem (clamped to 2048 outside [16,16384]), with upstream's
     *  fallback defaults and sanity clamps. Fills
     *  metrics[offset..offset+3] = {stPos, stSize, ulPos, ulSize} * ptSize. */
    public void styleMetrics(float pointSize, float[] metrics, int offset) {
        if (ulSize == 0f && ulPos == 0f) {
            int upem = unitsPerEm;
            if (upem < 16 || upem > 16384) upem = 2048;
            int[] os2 = tableSpan(0x4F532F32);   // 'OS/2'
            if (os2 == null || os2[1] < 30) {
                stSize = 0.05f;
                stPos = -0.4f;
            } else {
                stSize = i16(rawTtf, os2[0] + 26) / (float) upem;
                stPos = -i16(rawTtf, os2[0] + 28) / (float) upem;
                if (stSize < 0f) stSize = 0.05f;
                if (Math.abs(stPos) > 2.0f) stPos = -0.4f;
            }
            int[] post = tableSpan(0x706F7374);  // 'post'
            if (post == null || post[1] < 12) {
                ulSize = 0.05f;
                ulPos = 0.1f;
            } else {
                ulSize = i16(rawTtf, post[0] + 10) / (float) upem;
                ulPos = -i16(rawTtf, post[0] + 8) / (float) upem;
                if (ulSize < 0f) ulSize = 0.05f;
                if (Math.abs(ulPos) > 2.0f) ulPos = 0.1f;
            }
        }
        metrics[offset] = stPos * pointSize;
        metrics[offset + 1] = stSize * pointSize;
        metrics[offset + 2] = ulPos * pointSize;
        metrics[offset + 3] = ulSize * pointSize;
    }

    /** {offset, length} of a sfnt table in rawTtf, or null. */
    private int[] tableSpan(int tag) {
        if (rawTtf == null || rawTtf.length < 12) return null;
        int numTables = ((rawTtf[4] & 0xff) << 8) | (rawTtf[5] & 0xff);
        for (int i = 0; i < numTables; i++) {
            int rec = 12 + i * 16;
            if (rec + 16 > rawTtf.length) return null;
            int t = ((rawTtf[rec] & 0xff) << 24) | ((rawTtf[rec + 1] & 0xff) << 16)
                    | ((rawTtf[rec + 2] & 0xff) << 8) | (rawTtf[rec + 3] & 0xff);
            if (t == tag) {
                int off = ((rawTtf[rec + 8] & 0xff) << 24) | ((rawTtf[rec + 9] & 0xff) << 16)
                        | ((rawTtf[rec + 10] & 0xff) << 8) | (rawTtf[rec + 11] & 0xff);
                int len = ((rawTtf[rec + 12] & 0xff) << 24) | ((rawTtf[rec + 13] & 0xff) << 16)
                        | ((rawTtf[rec + 14] & 0xff) << 8) | (rawTtf[rec + 15] & 0xff);
                return new int[]{off, len};
            }
        }
        return null;
    }

    private static short i16(byte[] d, int off) {
        return (short) (((d[off] & 0xff) << 8) | (d[off + 1] & 0xff));
    }

    private double widthCff(String text, double fontSize) {
        // Advances from OUR FreeType's linearHoriAdvance (cff driver), the
        // same quantity the JDK reads; summed as float like
        // FontDesignMetrics. The cff interpreter owns per-glyph quirks a
        // table-side formula cannot reproduce (measured: 'y' at 13pt).
        final int slot = ftSlot();
        float total = 0f;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            final int gid = cmap != null ? cmap.glyphId(cp) : 0;
            final int adv = org.plantumlwasm.bridge.FreetypeBridge
                    .ftGetAdvance16_16(slot, gid, fontSize);
            if (adv > 0) total += adv / 65536f;
        }
        return total;
    }

    /** Width in pixels of the given text at the requested font size (with kern). */
    public double width(String text, double fontSize) {
        if (text == null || text.isEmpty()) return 0;
        if (cff) return widthCff(text, fontSize);
        double scale = fontSize / unitsPerEm;
        double total = 0;
        int prevGlyph = -1;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            int glyphId = cmap != null ? cmap.glyphId(cp) : 0;
            if (prevGlyph >= 0) {
                total += kern.get(prevGlyph, glyphId);
            }
            total += hmtx.advanceWidth(glyphId);
            prevGlyph = glyphId;
        }
        return total * scale;
    }

    /** Ascent in pixels at the requested font size (positive number). */
    public double ascent(double fontSize) {
        if (cff) return (float) (ascender * (double) xScale(fontSize) / 4194304.0);
        return ascender * fontSize / unitsPerEm;
    }

    /** Descent in pixels at the requested font size (positive number). */
    public double descent(double fontSize) {
        if (cff) return (float) (-descender * (double) xScale(fontSize) / 4194304.0);
        return -descender * fontSize / unitsPerEm;
    }

    /** Leading in pixels (hhea lineGap: the JDK LineMetrics getLeading).
     *  DejaVu's lineGap is 0, the TTF corpus is unchanged. */
    public double leading(double fontSize) {
        if (cff) return (float) (lineGap * (double) xScale(fontSize) / 4194304.0);
        return lineGap * fontSize / unitsPerEm;
    }

    public double lineHeight(double fontSize) {
        // JDK LineMetrics.getHeight() = ascent + descent + leading (hhea
        // lineGap). DejaVu's lineGap is 0, so the TTF corpus is unchanged.
        if (cff) return ascent(fontSize) + descent(fontSize)
                + (float) (lineGap * (double) xScale(fontSize) / 4194304.0);
        return (ascender - descender + lineGap) * fontSize / unitsPerEm;
    }

    public boolean canDisplay(int codepoint) {
        return cmap != null && cmap.glyphId(codepoint) != 0;
    }

    // ===================================================================
    // FreeType mono-raster support (v1.4, circled-char path only)
    // ===================================================================
    //
    // The sfntly metrics above remain the SINGLE source of text widths.
    // FreeType only steps in to rasterize a glyph as a mono bitmap
    // (RasterGraphics2D <- PortableImageTeaVM.createGraphics, via
    // UnusedSpace). The same embedded TTF is loaded into FT slot = the
    // Variant's ordinal, once per Variant.

    /** True if the Variant's FT slot has already received its FT_Face. */
    private static final boolean[] FT_LOADED = new boolean[Variant.values().length];

    /** Resolves family+style into a Variant WITHOUT loading sfntly or
     *  FreeType (used by the raster path to know the FT slot). Mirror of
     *  resolve(family, style) on the face-selection side. */
    public static Variant resolveVariant(String family, int style) {
        boolean bold = (style & BOLD) != 0;
        boolean italic = (style & ITALIC) != 0;
        // Test order: mono -> serif -> sans (default). Each family-specific
        // branch is gated by its BuildConfig flag (feature.fonts.default axis):
        // if the family isn't embedded, its text falls back to Sans and
        // re-diverges vs the CLI - empirical proof the axis acts (cf. div #3/#6).
        // The flags being `static final`, TeaVM tree-shakes the unreached
        // branch and its *Data classes.
        if (BuildConfig.FONT_MONO && isMonoFamily(family)) {
            return bold ? (italic ? Variant.MONO_BOLD_OBLIQUE : Variant.MONO_BOLD)
                        : (italic ? Variant.MONO_OBLIQUE      : Variant.MONO_REGULAR);
        }
        if (BuildConfig.FONT_SERIF && isSerifFamily(family)) {
            return bold ? (italic ? Variant.SERIF_BOLD_OBLIQUE : Variant.SERIF_BOLD)
                        : (italic ? Variant.SERIF_OBLIQUE      : Variant.SERIF_REGULAR);
        }
        return bold ? (italic ? Variant.BOLD_OBLIQUE : Variant.BOLD)
                    : (italic ? Variant.OBLIQUE      : Variant.REGULAR);
    }

    /** Loads (lazily, once) the Variant's TTF into the FT slot whose index
     *  = its ordinal, and returns that slot. The bytes are the SAME as those
     *  passed to sfntly (loadBytes), copied into the FreeType memory through
     *  bridge.ft_in. */
    public static int ftSlotFor(Variant v) {
        int slot = v.ordinal();
        if (!FT_LOADED[slot]) {
            loadFtSlot(slot, loadBytes(v), String.valueOf(v));
            FT_LOADED[slot] = true;
        }
        return slot;
    }

    // --- FreeType slots of USER faces (outline path) -------------------------
    // The C shim allocates MAX_FACES=96 slots; the Variants occupy [0, 12).
    // User faces receive dynamic slots starting at USER_SLOT_BASE,
    // re-assigned on each CHANGE of the set (applyUserFonts - the shim frees
    // the previous FT_Face of a reloaded slot). applyUserFonts' fingerprint
    // avoids any reload when the host passes the same bytes again (common
    // case), the shim not freeing the previous TTF buffer.

    private static final int USER_SLOT_BASE = 64;
    private static final int USER_SLOT_MAX = 96;   // = the C shim's MAX_FACES
    private static int nextUserFtSlot = USER_SLOT_BASE;

    /** FreeType slot of THIS face (outlines): the ordinal for a built-in
     *  Variant, a dynamic slot loaded from rawTtf for a user face. */
    public int ftSlot() {
        if (variant != null) return ftSlotFor(variant);
        if (!userFtLoaded) {
            if (userFtSlot < 0) {
                if (nextUserFtSlot >= USER_SLOT_MAX)
                    throw new IllegalStateException("no free FreeType slot left for user "
                            + "fonts (" + (USER_SLOT_MAX - USER_SLOT_BASE) + " max per render)");
                userFtSlot = nextUserFtSlot++;
            }
            loadFtSlot(userFtSlot, rawTtf, userOutlineKey);
            userFtLoaded = true;
        }
        return userFtSlot;
    }

    /** cmap gid of THIS face (0 = absent), for the paths that query FreeType
     *  by gid (the fm OFF strike's grid-fitted advance). */
    public int glyphId(int cp) {
        return cmap != null ? cmap.glyphId(cp) : 0;
    }

    /** Outline cache key of THIS face: the Variant's name (stable) for a
     *  built-in face, a per-generation key for a user face. */
    /** Raw sfnt bytes of this face (for the hb-module JDK shaping). */
    public byte[] rawTtfBytes() { return rawTtf; }

    public String outlineKey() {
        return variant != null ? variant.name() : userOutlineKey;
    }

    private static void loadFtSlot(int slot, byte[] ttf, String label) {
        FreetypeBridge.ftInit();
        FreetypeBridge.bridgeFtIn(
                FreetypeBridge.ftInputReserve(ttf.length),
                Address.ofData(ttf).toInt(),
                ttf.length);
        int rc = FreetypeBridge.ftFaceLoad(slot, ttf.length);
        if (rc != 0) {
            throw new RuntimeException(
                    "FT_New_Memory_Face failed for " + label + " (rc=" + rc + ")");
        }
    }
}
