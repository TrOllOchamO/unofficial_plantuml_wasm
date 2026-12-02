// PROVENANCE: our own code. Category: GLUE (runtime).
package org.plantumlwasm.runtime;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import net.sourceforge.plantuml.dot.ExeState;
import net.sourceforge.plantuml.dot.Graphviz;
import net.sourceforge.plantuml.dot.ProcessState;
import net.sourceforge.plantuml.teavm.GraphVizjsTeaVMEngine;

/**
 * {@link Graphviz} backed by the EMBEDDED graphviz engine (graphviz-emcc,
 * module m2), for the direct-dot legs (PSystemDot / @startdot) that upstream
 * runs through a dot process. The svek path does not come here (it short
 * circuits in DotStringFactory.getSvg); this impl serves the process-Graphviz
 * consumers that survive under TeaVM via the GraphvizRuntimeEnvironment
 * shadow.
 *
 * SVG only: the embedded engine renders -Tsvg (the byte-proven leg). Other
 * formats would need dot's own rasterizers (libgd), absent from
 * graphviz-emcc; they report a failed engine, documented out of scope like
 * PDF.
 */
public final class GraphvizTeaVM implements Graphviz {

    private final String dotString;
    private final String type;

    public GraphvizTeaVM(String dotString, String type) {
        this.dotString = dotString;
        this.type = type == null ? "svg" : type;
    }

    @Override
    public ProcessState createFile3(OutputStream os) {
        try {
            final String svg = GraphVizjsTeaVMEngine.renderDotToSvg(dotString);
            os.write(svg.getBytes(StandardCharsets.UTF_8));
            return ProcessState.TERMINATED_OK();
        } catch (Exception e) {
            return ProcessState.EXCEPTION(e);
        }
    }

    @Override
    public ExeState getExeState() {
        return "svg".equalsIgnoreCase(type) ? ExeState.OK : ExeState.DOES_NOT_EXIST;
    }

    @Override
    public String dotVersion() {
        return "graphviz-emcc";
    }

    @Override
    public boolean graphviz244onWindows() {
        return false;
    }

    @Override
    public File getDotExe() {
        return null;
    }
}
