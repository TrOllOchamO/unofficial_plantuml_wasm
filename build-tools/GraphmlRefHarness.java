// PROVENANCE: home-grown harness (HARNESS category: test asset, NOT embedded).
// Traced in docs/formats.md (GraphML) and patches/MANIFEST.md.
//
// Generates the "ground truth" GraphML reference via the upstream PlantUML API
// (FileFormat.GRAPHML → CucaDiagram.exportDiagramInternal → CucaDiagramGraphmlMaker
// → GraphmlDescriptionDiagram). PlantUML EXPOSES NO `-tgraphml` CLI flag
// (verified: net.sourceforge.plantuml.cli.CliFlag has neither T_GRAPHML nor
// -tgraphml; a `-tgraphml` silently falls back to the default PNG). The
// GraphML maker nonetheless stays reachable through the API (the SAME path as
// our wasm). This harness exercises it to provide a comparable byte reference:
// read the source on stdin, export the first block as GRAPHML, write to stdout.
// The classpath (cli-overlay clock + pristine jar, see tests/GenRefs.java) pins
// the clock like the wasm side; no effect here (GraphML carries neither date nor font).
// Output identical to the CLI if it existed: this is unmodified upstream code.
//
// Usage: java -cp <cli-overlay:jar> GraphmlRefHarness < source.puml > out.graphml
//   empty output + exit!=0 when the API throws (UnsupportedOperationException:
//   non-description diagram → no ref, excluded as NO_REF by Compare.java).

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import net.sourceforge.plantuml.BlockUml;
import net.sourceforge.plantuml.FileFormat;
import net.sourceforge.plantuml.FileFormatOption;
import net.sourceforge.plantuml.SourceStringReader;
import net.sourceforge.plantuml.core.Diagram;

public final class GraphmlRefHarness {
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream src = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = System.in.read(buf)) > 0) src.write(buf, 0, n);
        String source = new String(src.toByteArray(), StandardCharsets.UTF_8);

        SourceStringReader reader = new SourceStringReader(source);
        List<BlockUml> blocks = reader.getBlocks();
        if (blocks.isEmpty()) System.exit(3);
        Diagram diagram = blocks.get(0).getDiagram();

        FileFormatOption ffo = new FileFormatOption(FileFormat.GRAPHML);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Propagates UnsupportedOperationException for non-DescriptionDiagram
        // input → non-zero exit, no output (NO_REF, matching the wasm refusal).
        diagram.exportDiagram(out, 0, ffo);
        System.out.write(out.toByteArray());
        System.out.flush();
    }
}
