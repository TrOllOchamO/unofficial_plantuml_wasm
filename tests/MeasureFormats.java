// PROVENANCE: in-house tool (replaces the temporary format-measurement
// script). Category: HARNESS. Source-launch: `java tests/MeasureFormats.java`
// (or `make formats`).
//
// Measures the byte identity of ALL family×format pairs having committed
// refs (tests/refs/<family>/<format>/), on top of GenOurs' parallel+batched
// engine (JOBS/BATCH env). Families/formats are DISCOVERED from the refs
// tree: adding refs is enough to put them under measurement. SVG refs sit
// flat in tests/refs/<family>/: the families MeasureAll does not cover
// (MeasureAll.TYPES, plus its .no-byte families) are measured here in svg,
// so every pair is measured exactly once.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class MeasureFormats {

    public static void main(String[] args) throws Exception {
        List<String[]> pairs = new ArrayList<>();
        try (var fams = Files.newDirectoryStream(Path.of("tests/refs"))) {
            for (Path fam : fams) {
                if (!Files.isDirectory(fam)) continue;
                String name = fam.getFileName().toString();
                if (!List.of(MeasureAll.TYPES).contains(name)
                        && !Files.exists(Path.of("tests/corpus", name, ".no-byte"))) {
                    try (var svgs = Files.newDirectoryStream(fam, "*.svg")) {
                        if (svgs.iterator().hasNext()) pairs.add(new String[]{name, "svg"});
                    }
                }
                try (var subs = Files.newDirectoryStream(fam)) {
                    for (Path sub : subs)
                        if (Files.isDirectory(sub))
                            pairs.add(new String[]{fam.getFileName().toString(), sub.getFileName().toString()});
                }
            }
        }
        pairs.sort(java.util.Comparator.comparing(p -> p[0] + "/" + p[1]));

        // optional filter: keep the pairs whose family OR format equals one
        // of the args (e.g. `pdf` -> only the PDF pairs).
        if (args.length > 0) {
            var keep = java.util.Set.of(args);
            pairs.removeIf(p -> !keep.contains(p[0]) && !keep.contains(p[1]));
        }

        int totId = 0, totN = 0, fails = 0;
        for (String[] p : pairs) {
            String fam = p[0], fmt = p[1];
            int timeout = fam.equals("gantt-diagram") ? 300 : 60;
            GenOurs.render(fam, fmt, true, timeout);
            Compare.Stats st = Compare.compare(fam, fmt);
            System.out.printf("%s/%s : %d/%d = %.1f%%%n", fam, fmt, st.ident, st.total,
                    st.total > 0 ? 100.0 * st.ident / st.total : 0);
            totId += st.ident; totN += st.total;
            if (st.ident < st.total) fails++;
        }
        System.out.printf("FORMATS TOTAL : %d/%d = %.1f%% (%d pair(s) with a gap)%n",
                totId, totN, totN > 0 ? 100.0 * totId / totN : 0, fails);
    }
}
