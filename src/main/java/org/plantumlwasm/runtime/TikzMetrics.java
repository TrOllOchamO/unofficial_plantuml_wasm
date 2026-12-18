// PROVENANCE: our own code. Category: GLUE (runtime).
//
// TikZ text measurement without xelatex. The upstream StringBounderTikz
// measures every label by spawning a live `xelatex` process (LatexManager),
// which WASI cannot do. The measured box dimensions are a pure function of
// the font shaping, reproduced byte-for-byte by the harfbuzz measurement
// module (third-party/harfbuzz/shim.c, proven over 12000 fuzzed strings);
// this glue selects the Latin Modern face from the UFont and drives the
// module. The shadow StringBounderTikz (patches/upstream) calls dim/descent
// here, so LatexManager (and ProcessBuilder) never enter the wasm.
package org.plantumlwasm.runtime;

import java.nio.charset.StandardCharsets;

import net.sourceforge.plantuml.klimt.font.UFont;
import net.sourceforge.plantuml.klimt.geom.XDimension2D;

import org.plantumlwasm.bridge.HbBridge;

public final class TikzMetrics {

    private TikzMetrics() {}

    /** face index: 0 regular, 1 bold, 2 italic, 3 bolditalic. */
    private static int face(UFont font) {
        if (font == null) return 0;
        int f = 0;
        if (font.getFontFace().isBold()) f |= 1;
        if (font.getFontFace().isItalic()) f |= 2;
        return f;
    }

    private static boolean wrapped(UFont font) {
        return font != null && (font.getFontFace().isBold() || font.getFontFace().isItalic());
    }

    private static final String NBSP8 =
            "\u00A0\u00A0\u00A0\u00A0\u00A0\u00A0\u00A0\u00A0";

    /** Mirrors LatexManager.protectText for the whitespace that changes glyph
     *  advances, in its order: each tab expands to eight "~", then each
     *  leading/trailing whitespace run collapses to a single "~" (NOT to
     *  nothing). "~" is a LaTeX non-breaking space = TeX control space "\ ", so
     *  we emit U+00A0, which the shaping model measures as plain interword glue
     *  (\fontdimen2) ignoring the space factor: a "~" after sentence
     *  punctuation (a numbered list marker "1.~", tab-indented text) does not
     *  pick up the \fontdimen7 sentence bonus. Escaped specials (\#, \$,
     *  \guillemotleft{}, ...) render as their natural glyph, so the raw text
     *  otherwise measures identically. */
    private static byte[] utf8(String text) {
        return text.replace("\t", NBSP8)
                   .replaceAll("^\\s+|\\s+$", "\u00A0")
                   .getBytes(StandardCharsets.UTF_8);
    }

    /** TeX print_scaled (tex.web §103) then Double.parseDouble, exactly as
     *  LatexManager.getWidthHeightDepth parses xelatex's `\the\wd0` output.
     *  This is NOT sp/65536.0: TeX prints the scaled value as a decimal rounded
     *  to at most five places, and parseDouble of that string is a different
     *  double than the exact fraction (e.g. 454820sp -> "6.94" -> 6.94, not
     *  6.94000244). Feeding the CLI's double keeps the layout arithmetic
     *  bit-identical (pure IEEE ops on identical inputs). */
    static double parseScaled(int sp) {
        final StringBuilder b = new StringBuilder();
        if (sp < 0) { b.append('-'); sp = -sp; }
        b.append(sp / 65536).append('.');
        int s = 10 * (sp % 65536) + 5;
        int delta = 10;
        do {
            if (delta > 65536) s += 32768 - delta / 2;
            b.append((char) ('0' + s / 65536));
            s = 10 * (s % 65536);
            delta *= 10;
        } while (s > delta);
        return Double.parseDouble(b.toString());
    }

    // ---- formulas (font == null): the REAL embedded XeTeX -----------------
    // Upstream styleText(null, text) typesets "$text$" through LatexManager's
    // xelatex. Here: the xetex-bridge.wasm module (cross-compiled XeTeX
    // TeX Live branch2025, fmt with the LatexManager preamble embedded,
    // Latin Modern OpenType fonts from the pack for the TU encoding), the
    // SAME engine as the reference: byte-identical to the container's
    // xelatex over the whole bench, arbitrary macros and text-inside-formula
    // included (tracker E4). A TeX error propagates LOUDLY: on the CLI the
    // same formula would fail LatexManager the same way (crash parity).
    // LRU cache 128 = mirror of LatexManager.LruCache(128).

    private static final int MATH_LRU = 128;
    private static final java.util.LinkedHashMap<String, double[]> MATH_CACHE =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, double[]> e) {
                    return size() > MATH_LRU;
                }
            };

    /** w/h/d in pt (doubles parsed from the \the strings, like
     *  LatexManager.getWidthHeightDepth). */
    private static final java.util.regex.Pattern MEASURE_PATTERN =
            java.util.regex.Pattern.compile("\\*?[\\d.]+pt,[\\d.]+pt,[\\d.]+pt");

    private static double[] mathWhd(String formula) {
        if (!org.plantumlwasm.config.BuildConfig.FORMAT_LATEX)
            throw new IllegalStateException("format.latex=false");
        double[] hit = MATH_CACHE.get(formula);
        if (hit != null) return hit;
        final String text = "$" + formula + "$";
        // The exact LatexManager terminal protocol (TEMPLATE_PREFIX/SUFFIX),
        // fed to the embedded XeTeX as its terminal; the trailing empty line
        // answers the error-advice prompt on the halt path (top-level no-op
        // otherwise), \end{document} ends a successful run.
        final String stream = "\\begin{document}\n"
                + "\\typeout{latex_query_start}\n"
                + "{\\sbox0{" + text + "}\\typeout{\\the\\wd0,\\the\\ht0,\\the\\dp0}}\n"
                + "\n"
                + "\\end{document}\n";
        final byte[] out = org.plantumlwasm.bridge.TexBridge.run(
                stream.getBytes(StandardCharsets.UTF_8));
        final String terminal = new String(out, StandardCharsets.UTF_8);
        // LatexManager reader, replayed verbatim: the constructor consumed
        // lines up to the "*latex_query_start" echo; expect("*", "pt") then
        // collects lines until one ENDS with "pt" - or, at the CLI, until the
        // halted xelatex process dies, whose last written line is
        // "Transcript written on texput.log." (our virtual EOF: the embedded
        // engine keeps going after the halt transcript, the reference reader
        // never saw those bytes). The LAST collected line must match
        // \*?N pt,N pt,N pt; otherwise the upstream IllegalArgumentException
        // carries the whole trimmed read - byte-identical to the reference
        // (same engine, same halt transcript).
        final String[] lines = terminal.split("\n", -1);
        int i = 0;
        while (i < lines.length && !lines[i].startsWith("*latex_query_start")) i++;
        if (i == lines.length)
            throw new IllegalStateException("xetex : echo latex_query_start absent :\n" + terminal);
        final StringBuilder sb = new StringBuilder();
        for (int j = i + 1; j < lines.length; j++) {
            sb.append(lines[j]).append('\n');
            if (lines[j].endsWith("pt")) break;
            if (lines[j].startsWith("Transcript written on ")) break;
        }
        final String read = sb.toString().trim();
        final int nl = read.lastIndexOf('\n');
        final String last = nl > 0 ? read.substring(nl + 1) : read;
        if (!MEASURE_PATTERN.matcher(last).matches())
            throw new IllegalArgumentException(
                    "cannot get width, height, depth, text: " + text + ", message: " + read);
        final String[] pts = last.replace("*", "").split(",", 3);
        final double[] whd = {
            Double.parseDouble(pts[0].replace("pt", "")),
            Double.parseDouble(pts[1].replace("pt", "")),
            Double.parseDouble(pts[2].replace("pt", "")),
        };
        MATH_CACHE.put(formula, whd);
        return whd;
    }

    /** Reproduces StringBounderTikz.calculateDimension: (width, height+depth)
     *  in points. width/height/depth are parsed SEPARATELY (as the CLI reads
     *  the three `\the` values) then height and depth summed as doubles. Empty
     *  text keeps the upstream space-width fallback. */
    public static XDimension2D dim(UFont font, String text) {
        // Static gate: with format.latex off, TikZ metrics (harfbuzz + xetex
        // modules) are unreachable and shaken off with their data modules.
        if (!org.plantumlwasm.config.BuildConfig.FORMAT_LATEX)
            throw new IllegalStateException("format.latex=false");
        if (font == null) {
            final double[] whd = mathWhd(text);
            double height = whd[1] + whd[2];
            if (height == 0.0 && text.trim().isEmpty())
                height = mathWhd(" ")[0];
            return new XDimension2D(whd[0], height);
        }
        final HbBridge.WHD m = HbBridge.measure(utf8(text), face(font), wrapped(font));
        double height = parseScaled(m.height) + parseScaled(m.depth);
        if (height == 0.0 && text.trim().isEmpty()) {
            final HbBridge.WHD sp = HbBridge.measure(" ".getBytes(StandardCharsets.UTF_8), face(font), wrapped(font));
            height = parseScaled(sp.width);
        }
        return new XDimension2D(parseScaled(m.width), height);
    }

    /** Reproduces StringBounderTikz.getDescent: the depth in points. */
    public static double descent(UFont font, String text) {
        if (!org.plantumlwasm.config.BuildConfig.FORMAT_LATEX)
            throw new IllegalStateException("format.latex=false");
        if (font == null)
            return mathWhd(text)[2];
        return parseScaled(HbBridge.measure(utf8(text), face(font), wrapped(font)).depth);
    }
}
