// PROVENANCE: home-grown code. Category: GLUE.
/*
 * Current output format, consumed by embedded diagrams ({{salt}}, {{uml}},
 * ...) via the build-time ASM rewrite of patches/plantuml/PatchTeaVmGuards
 * (~embedfmt mode).
 *
 * Context: under TeaVM, ALL formats share StringBounderTeaVM for text
 * measurement, whose getFileFormat() returns FileFormat.SVG HARD-CODED. Yet
 * EmbeddedDiagram.drawU picks the sub-render's format via
 * stringBounder.getFileFormat(): a widget embedded in a PNG render was
 * therefore encoded as SVG and then re-read by SImageIO.read (PNG decoder)
 * which failed ("Bad PNG signature"), leaving the widget empty
 * (salt-032..035).
 *
 * The patcher rewrites EmbeddedDiagram.drawU's getFileFormat() calls to
 * EmbedFormat.of(StringBounder): the sub-diagram is then rendered in the
 * REAL output format (PNG inside a PNG, SVG inside an SVG). WasmEntry sets
 * CURRENT to the requested format before each exportDiagram; the wasm being
 * single-threaded, the value stays constant for the whole render (including
 * nested sub-renders, which therefore inherit the parent format).
 */
package org.plantumlwasm.runtime;

import net.sourceforge.plantuml.FileFormat;
import net.sourceforge.plantuml.klimt.font.StringBounder;

public final class EmbedFormat {
    private EmbedFormat() {}

    public static FileFormat CURRENT;

    /** An embedded sub-diagram's format: the current output format, falling
     *  back to the bounder's (hard-coded SVG) when not configured. */
    public static FileFormat of(StringBounder sb) {
        return CURRENT != null ? CURRENT : sb.getFileFormat();
    }

    /** Rewrite of {@code stringBounder.matchesProperty(prop)} in
     *  EmbeddedDiagram.calculateDimensionSlow: StringBounderTeaVM returns true
     *  for "SVG" HARD-CODED, which ALWAYS sized the sub-diagram through the
     *  SVG path (widget 1..3 px larger than the real PNG render). We answer
     *  according to the REAL output format (comparison by name(): same
     *  precaution as requireCompiled against the enum GETSTATIC under lazy
     *  classinit). */
    public static boolean matches(StringBounder sb, String prop) {
        if (CURRENT == null) return sb.matchesProperty(prop);
        final String n = CURRENT.name();
        if ("SVG".equalsIgnoreCase(prop)) return n.startsWith("SVG");
        if ("TIKZ".equalsIgnoreCase(prop)) return n.startsWith("LATEX");
        return false;
    }

    /** Same swap for the sites that query the UGraphic (AtomMath.drawU): the
     *  LimitFinder pass's UGraphic delegates matchesProperty to the bounder
     *  (StringBounderTeaVM, "SVG"=true hard-coded), which drew the SVG
     *  fallback into a PNG render's canvas computation. */
    public static boolean matchesUg(net.sourceforge.plantuml.klimt.drawing.UGraphic ug, String prop) {
        if (CURRENT == null) return ug.matchesProperty(prop);
        final String n = CURRENT.name();
        if ("SVG".equalsIgnoreCase(prop)) return n.startsWith("SVG");
        if ("TIKZ".equalsIgnoreCase(prop)) return n.startsWith("LATEX");
        return false;
    }
}
